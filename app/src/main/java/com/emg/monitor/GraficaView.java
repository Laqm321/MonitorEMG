package com.emg.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * Gráfica en tiempo real: señal EMG (azul), umbral (rojo discontinuo)
 * y zonas de contracción detectada (sombreado verde).
 * Muestra los últimos 10 s (500 puntos a 50 Hz).
 */
public class GraficaView extends View {

    private static final int CAPACIDAD = 500;     // 10 s a 50 muestras/s
    private static final float SEGUNDOS = 10f;

    private final float[] datos = new float[CAPACIDAD];
    private final boolean[] activos = new boolean[CAPACIDAD];
    private int inicio = 0;   // índice del dato más antiguo
    private int cantidad = 0;
    private float umbral = 0;

    private final Paint pSenal = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pUmbral = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pActivo = new Paint();
    private final Paint pRejilla = new Paint();
    private final Paint pTexto = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path camino = new Path();

    public GraficaView(Context c) { super(c); init(); }
    public GraficaView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        float d = getResources().getDisplayMetrics().density;

        pSenal.setColor(Color.rgb(31, 111, 235));
        pSenal.setStyle(Paint.Style.STROKE);
        pSenal.setStrokeWidth(2.2f * d);
        pSenal.setStrokeJoin(Paint.Join.ROUND);

        pUmbral.setColor(Color.rgb(201, 67, 58));
        pUmbral.setStyle(Paint.Style.STROKE);
        pUmbral.setStrokeWidth(1.8f * d);
        pUmbral.setPathEffect(new DashPathEffect(new float[]{10 * d, 6 * d}, 0));

        pActivo.setColor(Color.argb(45, 46, 158, 91));

        pRejilla.setColor(Color.rgb(232, 235, 240));
        pRejilla.setStrokeWidth(1f * d);

        pTexto.setColor(Color.rgb(122, 133, 147));
        pTexto.setTextSize(11f * d);
    }

    public synchronized void agregar(float valor, boolean activo) {
        int pos = (inicio + cantidad) % CAPACIDAD;
        if (cantidad < CAPACIDAD) {
            cantidad++;
        } else {
            inicio = (inicio + 1) % CAPACIDAD;
        }
        datos[pos] = valor;
        activos[pos] = activo;
        postInvalidateOnAnimation();
    }

    public synchronized void setUmbral(float u) {
        umbral = u;
        postInvalidateOnAnimation();
    }

    public synchronized void limpiar() {
        inicio = 0;
        cantidad = 0;
        postInvalidateOnAnimation();
    }

    @Override
    protected synchronized void onDraw(Canvas c) {
        super.onDraw(c);
        float d = getResources().getDisplayMetrics().density;

        float izq = 44 * d, der = getWidth() - 12 * d;
        float arr = 14 * d, aba = getHeight() - 26 * d;
        float ancho = der - izq, alto = aba - arr;
        if (ancho <= 0 || alto <= 0) return;

        // Escala vertical automática
        float max = umbral * 1.4f;
        for (int i = 0; i < cantidad; i++) {
            float v = datos[(inicio + i) % CAPACIDAD];
            if (v > max) max = v;
        }
        if (max <= 0) max = 1;
        max *= 1.1f;

        // Rejilla y etiquetas del eje Y
        for (int i = 0; i <= 4; i++) {
            float y = aba - alto * i / 4f;
            c.drawLine(izq, y, der, y, pRejilla);
            String etiqueta = formato(max * i / 4f);
            c.drawText(etiqueta, 4 * d, y + 4 * d, pTexto);
        }
        // Etiquetas del eje X (segundos)
        for (int s = 0; s <= 10; s += 2) {
            float x = izq + ancho * s / SEGUNDOS;
            c.drawLine(x, arr, x, aba, pRejilla);
            c.drawText((s - 10) + " s", x - 10 * d, aba + 17 * d, pTexto);
        }

        float paso = ancho / (CAPACIDAD - 1);
        float desplaz = (CAPACIDAD - cantidad) * paso;   // los datos crecen desde la derecha

        // Zonas de contracción
        for (int i = 0; i < cantidad; i++) {
            if (activos[(inicio + i) % CAPACIDAD]) {
                float x = izq + desplaz + i * paso;
                c.drawRect(x - paso / 2, arr, x + paso / 2 + 1, aba, pActivo);
            }
        }

        // Umbral
        if (umbral > 0) {
            float yU = aba - alto * (umbral / max);
            c.drawLine(izq, yU, der, yU, pUmbral);
        }

        // Señal
        if (cantidad > 1) {
            camino.reset();
            for (int i = 0; i < cantidad; i++) {
                float v = datos[(inicio + i) % CAPACIDAD];
                float x = izq + desplaz + i * paso;
                float y = aba - alto * (v / max);
                if (i == 0) camino.moveTo(x, y); else camino.lineTo(x, y);
            }
            c.drawPath(camino, pSenal);
        } else {
            pTexto.setTextAlign(Paint.Align.CENTER);
            c.drawText("Pulsa INICIAR para comenzar", izq + ancho / 2, arr + alto / 2, pTexto);
            pTexto.setTextAlign(Paint.Align.LEFT);
        }
    }

    private static String formato(float v) {
        if (v >= 1_000_000) return String.format("%.1fM", v / 1_000_000f);
        if (v >= 1000) return String.format("%.1fk", v / 1000f);
        return String.valueOf(Math.round(v));
    }
}
