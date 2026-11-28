package com.emg.monitor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Monitor EMG: se conecta por Bluetooth al ESP32 ("EMG_ESP32"),
 * envía "S" (iniciar) y "P" (finalizar) y grafica la señal recibida.
 *
 * Protocolo de líneas que envía el ESP32:
 *   M:texto          mensaje de estado
 *   U:umbral         umbral calculado
 *   D:senal,activo   dato (activo = 0 o 1)
 */
@SuppressLint("MissingPermission")
public class MainActivity extends Activity {

    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String NOMBRE_ESP32 = "EMG_ESP32";
    private static final int REQ_PERMISO = 10;

    private BluetoothAdapter adaptador;
    private BluetoothSocket socket;
    private OutputStream salida;
    private volatile boolean conectado = false;
    private volatile boolean conectando = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService escritor = Executors.newSingleThreadExecutor();

    private GraficaView grafica;
    private TextView txtEstado, txtValor, txtUmbral, txtActivo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        grafica = findViewById(R.id.grafica);
        txtEstado = findViewById(R.id.txtEstado);
        txtValor = findViewById(R.id.txtValor);
        txtUmbral = findViewById(R.id.txtUmbral);
        txtActivo = findViewById(R.id.txtActivo);
        Button btnIniciar = findViewById(R.id.btnIniciar);
        Button btnFinalizar = findViewById(R.id.btnFinalizar);

        adaptador = BluetoothAdapter.getDefaultAdapter();

        btnIniciar.setOnClickListener(v -> iniciar());
        btnFinalizar.setOnClickListener(v -> finalizar());
    }

    // ================= BOTONES =================

    private void iniciar() {
        if (adaptador == null) {
            aviso("Este teléfono no tiene Bluetooth");
            return;
        }
        if (!tienePermiso()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERMISO);
            return;
        }
        if (!adaptador.isEnabled()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        if (conectado) {
            grafica.limpiar();
            enviar("S");
        } else if (!conectando) {
            elegirDispositivo();
        }
    }

    private void finalizar() {
        if (conectado) {
            enviar("P");
            estado("Medición finalizada");
            txtActivo.setText("—");
        } else {
            aviso("No hay conexión con el ESP32");
        }
    }

    // ================= BLUETOOTH =================

    private boolean tienePermiso() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] resultados) {
        super.onRequestPermissionsResult(requestCode, permissions, resultados);
        if (requestCode == REQ_PERMISO) {
            if (resultados.length > 0 && resultados[0] == PackageManager.PERMISSION_GRANTED) {
                iniciar();
            } else {
                aviso("Se necesita el permiso de Bluetooth para conectar");
            }
        }
    }

    private void elegirDispositivo() {
        Set<BluetoothDevice> emparejados = adaptador.getBondedDevices();
        if (emparejados == null || emparejados.isEmpty()) {
            aviso("Primero empareja el ESP32 en Ajustes > Bluetooth");
            return;
        }
        // Si existe "EMG_ESP32", se conecta directamente
        for (BluetoothDevice d : emparejados) {
            if (NOMBRE_ESP32.equals(d.getName())) {
                conectar(d);
                return;
            }
        }
        // Si no, se muestra la lista de dispositivos emparejados
        final List<BluetoothDevice> lista = new ArrayList<>(emparejados);
        String[] nombres = new String[lista.size()];
        for (int i = 0; i < lista.size(); i++) {
            String n = lista.get(i).getName();
            nombres[i] = (n != null ? n : "Sin nombre") + "\n" + lista.get(i).getAddress();
        }
        new AlertDialog.Builder(this)
                .setTitle("Elige el ESP32")
                .setItems(nombres, (dlg, i) -> conectar(lista.get(i)))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void conectar(BluetoothDevice dispositivo) {
        conectando = true;
        estado("Conectando con " + dispositivo.getName() + "…");

        new Thread(() -> {
            BluetoothSocket s = null;
            try {
                s = dispositivo.createRfcommSocketToServiceRecord(SPP_UUID);
                s.connect();
            } catch (IOException e1) {
                // Alternativa usada por algunos teléfonos con el ESP32
                try {
                    if (s != null) s.close();
                    Method m = dispositivo.getClass().getMethod("createRfcommSocket", int.class);
                    s = (BluetoothSocket) m.invoke(dispositivo, 1);
                    s.connect();
                } catch (Exception e2) {
                    cerrarSilencioso(s);
                    conectando = false;
                    ui.post(() -> estado("No se pudo conectar. ¿Está encendido el ESP32?"));
                    return;
                }
            }

            try {
                socket = s;
                salida = s.getOutputStream();
                conectado = true;
                conectando = false;
                ui.post(() -> {
                    estado("Conectado");
                    grafica.limpiar();
                });
                enviar("S");
                leer(s);
            } catch (IOException e) {
                // la lectura terminó
            } finally {
                desconectado();
            }
        }).start();
    }

    private void leer(BluetoothSocket s) throws IOException {
        BufferedReader lector = new BufferedReader(new InputStreamReader(s.getInputStream()));
        String linea;
        while (conectado && (linea = lector.readLine()) != null) {
            procesar(linea.trim());
        }
    }

    private void procesar(String linea) {
        try {
            if (linea.startsWith("D:")) {
                String[] p = linea.substring(2).split(",");
                final float valor = Float.parseFloat(p[0]);
                final boolean activo = p.length > 1 && p[1].trim().equals("1");
                grafica.agregar(valor, activo);
                ui.post(() -> {
                    txtValor.setText(String.valueOf(Math.round(valor)));
                    txtActivo.setText(activo ? "ACTIVO" : "Reposo");
                    txtActivo.setTextColor(activo ? 0xFF2E9E5B : 0xFF7A8593);
                });
            } else if (linea.startsWith("U:")) {
                final float u = Float.parseFloat(linea.substring(2));
                grafica.setUmbral(u);
                ui.post(() -> txtUmbral.setText(String.valueOf(Math.round(u))));
            } else if (linea.startsWith("M:")) {
                final String msg = linea.substring(2);
                ui.post(() -> estado(msg));
            }
        } catch (Exception ignorado) {
            // línea incompleta o corrupta: se descarta
        }
    }

    private void enviar(String comando) {
        escritor.execute(() -> {
            try {
                if (salida != null) {
                    salida.write((comando + "\n").getBytes());
                    salida.flush();
                }
            } catch (IOException e) {
                desconectado();
            }
        });
    }

    private void desconectado() {
        boolean estaba = conectado;
        conectado = false;
        conectando = false;
        cerrarSilencioso(socket);
        socket = null;
        salida = null;
        if (estaba) ui.post(() -> estado("Conexión perdida. Pulsa INICIAR para reconectar"));
    }

    private static void cerrarSilencioso(BluetoothSocket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignorado) { }
        }
    }

    // ================= UTILIDADES =================

    private void estado(String texto) {
        txtEstado.setText(texto);
    }

    private void aviso(String texto) {
        Toast.makeText(this, texto, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        if (conectado) {
            try {
                if (salida != null) salida.write("P\n".getBytes());
            } catch (IOException ignorado) { }
        }
        conectado = false;
        cerrarSilencioso(socket);
        escritor.shutdownNow();
        super.onDestroy();
    }
}
