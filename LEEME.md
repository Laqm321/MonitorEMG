# Monitor EMG: app Android + ESP32 por Bluetooth

La app tiene dos botones, **INICIAR** y **FINALIZAR**, y una gráfica en tiempo real con la señal EMG (azul), el umbral (rojo discontinuo) y las zonas de contracción detectada (verde).

---

## 1. Cargar el código en el ESP32

1. Abre `ESP32_EMG_Bluetooth/ESP32_EMG_Bluetooth.ino` en el IDE de Arduino.
2. Placa: **ESP32 Dev Module**. Necesitas la librería `EMGFilters`, la misma que ya usabas.
3. Súbelo. El ESP32 aparecerá por Bluetooth con el nombre **EMG_ESP32**.

---

## 2. Obtener el APK

### Opción A: GitHub, sin instalar nada (recomendada)

1. Crea un repositorio nuevo en github.com.
2. Sube **todo el contenido** de esta carpeta, incluida la carpeta oculta `.github`. Lo más fácil es arrastrarla con "Add file → Upload files".
3. Entra en la pestaña **Actions**. La compilación arranca sola y tarda unos 3–5 minutos.
4. Cuando termine con el check verde, abre la ejecución y descarga **MonitorEMG-apk** en la sección *Artifacts*.
5. Descomprime el zip: dentro está `app-debug.apk`.

### Opción B: Android Studio

1. Abre esta carpeta con *File → Open*.
2. Espera a que termine la sincronización de Gradle.
3. Ve a *Build → Build App Bundle(s) / APK(s) → Build APK(s)*.
4. El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

---

## 3. Instalar y usar

1. Copia `app-debug.apk` al teléfono y ábrelo. Acepta "instalar apps de origen desconocido".
2. En **Ajustes → Bluetooth** del teléfono, empareja **EMG_ESP32**.
3. Abre **Monitor EMG** y pulsa **INICIAR**:
   - la app se conecta al ESP32;
   - el ESP32 calibra durante 5 s, con el músculo relajado;
   - después empieza la gráfica.
4. Pulsa **FINALIZAR** para detener la medición. Si vuelves a pulsar **INICIAR**, se recalibra y se mide de nuevo.

---

## Ajustes útiles

| Qué | Dónde | Efecto |
|---|---|---|
| `FACTOR_K` | código ESP32 | Súbelo (5) si se activa con ruido; bájalo (3) si no detecta contracciones leves |
| `NOMBRE_BT` | código ESP32 | Nombre Bluetooth (si lo cambias, la app te mostrará la lista para elegirlo) |
| `CAPACIDAD` | `GraficaView.java` | Puntos visibles en la gráfica (500 = 10 s) |

El Serial Plotter del IDE sigue funcionando: también puedes enviar `S` o `P` desde el Monitor Serie.
