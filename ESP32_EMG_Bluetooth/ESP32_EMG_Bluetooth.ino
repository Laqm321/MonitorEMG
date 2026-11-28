/*
 * Basado en el ejemplo de OYMotion Inc. (Copyright 2017, licencia BSD)
 * Adaptado para ESP32 DevKit - señal suavizada + control por Bluetooth
 *
 * Comandos (desde la app "Monitor EMG" o el Monitor Serie):
 *   S  -> calibra (5 s en reposo) y empieza a medir
 *   P  -> detiene la medición
 *
 * Mensajes que se envían por Bluetooth a la app:
 *   M:texto          estado
 *   U:umbral         umbral calculado
 *   D:senal,activo   dato (50 por segundo)
 */

#include <Arduino.h>
#include "BluetoothSerial.h"
#include "EMGFilters.h"

#if !defined(CONFIG_BT_ENABLED) || !defined(CONFIG_BLUEDROID_ENABLED)
#error "Bluetooth no habilitado. Usa una placa ESP32 clasica (ESP32 Dev Module)."
#endif

// ================= CONFIGURACIÓN =================
#define NOMBRE_BT        "EMG_ESP32"
#define SensorInputPin   34     // GPIO34 (D34)
#define TIEMPO_CALIB_MS  5000   // calibración con músculo relajado
#define VENTANA          100    // suavizado: promedio de 100 ms
#define CADA_N_MUESTRAS  20     // envía 1 de cada 20 (50 por segundo)
#define FACTOR_K         4.0    // umbral = media + K x desviación en reposo

BluetoothSerial SerialBT;
EMGFilters myFilter;

SAMPLE_FREQUENCY sampleRate = SAMPLE_FREQ_1000HZ;
NOTCH_FREQUENCY  humFreq    = NOTCH_FREQ_60HZ;   // Perú: 60 Hz

long Threshold = 0;
bool midiendo  = false;

unsigned long periodoUs;
unsigned long proximaMuestra;

// Para el suavizado (promedio móvil)
long    bufferSuav[VENTANA];
int     indiceBuf = 0;
int64_t sumaBuf   = 0;

int contador = 0;

// ---------- Envío de mensajes ----------
void mensaje(const char* texto) {
  Serial.println(texto);
  SerialBT.print("M:");
  SerialBT.println(texto);
}

// ---------- Lee, filtra y eleva al cuadrado ----------
long leerEnvolvente() {
  int valor    = analogRead(SensorInputPin);
  int filtrado = myFilter.update(valor);
  return (long)filtrado * filtrado;
}

// ---------- Promedio de las últimas VENTANA muestras ----------
long suavizar(long nuevo) {
  sumaBuf -= bufferSuav[indiceBuf];
  bufferSuav[indiceBuf] = nuevo;
  sumaBuf += nuevo;
  indiceBuf = (indiceBuf + 1) % VENTANA;
  return (long)(sumaBuf / VENTANA);
}

// ---------- Mantiene 1000 muestras por segundo ----------
void esperarSiguienteMuestra() {
  while ((long)(micros() - proximaMuestra) < 0) { }
  proximaMuestra += periodoUs;
  if ((long)(micros() - proximaMuestra) > 0) {
    proximaMuestra = micros() + periodoUs;
  }
}

// ---------- Reinicia filtro y promedio ----------
void reiniciar() {
  myFilter.init(sampleRate, humFreq, true, true, true);
  for (int i = 0; i < VENTANA; i++) bufferSuav[i] = 0;
  sumaBuf   = 0;
  indiceBuf = 0;
  contador  = 0;
}

// ---------- Calibración: media + K·desviación en reposo ----------
void calibrar() {
  reiniciar();
  mensaje("Calibrando: manten el musculo RELAJADO (5 s)");
  proximaMuestra = micros();

  // Medio segundo para estabilizar filtros y llenar el promedio
  for (int i = 0; i < 500; i++) {
    esperarSiguienteMuestra();
    suavizar(leerEnvolvente());
  }

  double suma = 0, suma2 = 0;
  long n = 0;
  unsigned long inicio = millis();
  while (millis() - inicio < TIEMPO_CALIB_MS) {
    esperarSiguienteMuestra();
    double s = suavizar(leerEnvolvente());
    suma  += s;
    suma2 += s * s;
    n++;
  }

  double media    = suma / n;
  double varianza = suma2 / n - media * media;
  if (varianza < 0) varianza = 0;
  double desv = sqrt(varianza);
  Threshold = (long)(media + FACTOR_K * desv);
  if (Threshold < 1) Threshold = 1;

  Serial.print("Media reposo = ");  Serial.print((long)media);
  Serial.print("  Desv = ");        Serial.print((long)desv);
  Serial.print("  Umbral = ");      Serial.println(Threshold);

  SerialBT.print("U:");
  SerialBT.println(Threshold);
  mensaje("Midiendo: contrae el musculo");
}

// ---------- Lee comandos S / P ----------
void revisarComandos() {
  while (SerialBT.available() || Serial.available()) {
    char c = SerialBT.available() ? SerialBT.read() : Serial.read();
    if (c == 'S' || c == 's') {
      midiendo = false;
      calibrar();
      midiendo = true;
      proximaMuestra = micros();
    } else if (c == 'P' || c == 'p') {
      if (midiendo) mensaje("Medicion detenida");
      midiendo = false;
    }
  }
}

void setup() {
  Serial.begin(115200);
  analogReadResolution(12);
  analogSetPinAttenuation(SensorInputPin, ADC_11db);

  SerialBT.begin(NOMBRE_BT);

  periodoUs      = 1000000UL / sampleRate;
  proximaMuestra = micros();
  reiniciar();

  Serial.println("Listo. Conecta la app y pulsa INICIAR (o envia 'S').");
}

void loop() {
  revisarComandos();

  if (!midiendo) {
    delay(10);
    return;
  }

  // Si el teléfono se desconecta, se detiene la medición
  // (se sigue midiendo si se controla desde el Monitor Serie)
  static bool habiaCliente = false;
  bool hayCliente = SerialBT.hasClient();
  if (habiaCliente && !hayCliente) {
    midiendo = false;
    Serial.println("Telefono desconectado: medicion detenida");
    habiaCliente = false;
    return;
  }
  habiaCliente = hayCliente;

  esperarSiguienteMuestra();
  long senal = suavizar(leerEnvolvente());

  // Detección con histéresis
  static bool activo = false;
  if (!activo && senal > Threshold)       activo = true;
  if ( activo && senal < Threshold * 0.8) activo = false;

  contador++;
  if (contador >= CADA_N_MUESTRAS) {
    contador = 0;

    // Para el Serial Plotter del IDE de Arduino
    Serial.print("EMG:");     Serial.print(senal);
    Serial.print(",Umbral:"); Serial.print(Threshold);
    Serial.print(",Activo:"); Serial.println(activo ? Threshold : 0);

    // Para la app
    if (hayCliente) {
      SerialBT.print("D:");
      SerialBT.print(senal);
      SerialBT.print(",");
      SerialBT.println(activo ? 1 : 0);
    }
  }
}
