package mx.edu.uth.gps360;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;

public class TrayectoActivity extends AppCompatActivity {

    private EditText etTrayecto;
    private Button btnCaptura;
    private TextView tvEstado;
    private TextView tvUltimaCoordenada;

    private boolean capturando = false;
    private int puntosEnviados = 0;
    private String usuario;
    private String trayecto;

    private final ActivityResultLauncher<String[]> permisosLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    resultado -> {
                        Boolean fineUbicacion = resultado.get(Manifest.permission.ACCESS_FINE_LOCATION);
                        Boolean coarseUbicacion = resultado.get(Manifest.permission.ACCESS_COARSE_LOCATION);

                        if (Boolean.TRUE.equals(fineUbicacion) || Boolean.TRUE.equals(coarseUbicacion)) {
                            iniciarServicioCaptura();
                        } else {
                            Toast.makeText(this,
                                    "Se necesita el permiso de ubicacion",
                                    Toast.LENGTH_LONG).show();
                        }
                    });

    private final BroadcastReceiver receptorEstadoServicio = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !CapturaService.ACTION_ACTUALIZAR_ESTADO.equals(intent.getAction())) {
                return;
            }

            boolean activo = intent.getBooleanExtra(CapturaService.EXTRA_SERVICIO_ACTIVO, capturando);
            puntosEnviados = intent.getIntExtra(CapturaService.EXTRA_PUNTOS_ENVIADOS, puntosEnviados);
            String estadoTexto = intent.getStringExtra(CapturaService.EXTRA_ESTADO_TEXTO);
            String ultimaCoord = intent.getStringExtra(CapturaService.EXTRA_ULTIMA_COORD);

            if (estadoTexto != null) {
                tvEstado.setText(estadoTexto);
            }
            if (ultimaCoord != null) {
                tvUltimaCoordenada.setText(ultimaCoord);
            }

            if (!activo && capturando) {
                aplicarEstadoDetenido(false);
            }
        }
    };

    private void validarYComenzar() {
        trayecto = etTrayecto.getText().toString().trim();
        if (trayecto.isEmpty()) {
            etTrayecto.setError("Escribe el nombre del trayecto");
            return;
        }

        List<String> permisosFaltantes = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            permisosFaltantes.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            permisosFaltantes.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            permisosFaltantes.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        if (permisosFaltantes.isEmpty()) {
            iniciarServicioCaptura();
        } else {
            permisosLauncher.launch(permisosFaltantes.toArray(new String[0]));
        }
    }

    private void iniciarServicioCaptura() {
        capturando = true;
        puntosEnviados = 0;

        etTrayecto.setEnabled(false);
        btnCaptura.setText("Detener captura");
        btnCaptura.setBackgroundTintList(
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.captura_detener))
        );
        tvEstado.setText("Capturando... esperando la primera coordenada");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Intent serviceIntent = new Intent(this, CapturaService.class);
        serviceIntent.putExtra(CapturaService.EXTRA_USUARIO, usuario);
        serviceIntent.putExtra(CapturaService.EXTRA_TRAYECTO, trayecto);
        ContextCompat.startForegroundService(this, serviceIntent);
    }

    private void detenerCaptura() {
        Intent serviceIntent = new Intent(this, CapturaService.class);
        stopService(serviceIntent);
        aplicarEstadoDetenido(true);
    }

    private void aplicarEstadoDetenido(boolean detenerServicioEnCurso) {
        capturando = false;
        etTrayecto.setEnabled(true);
        btnCaptura.setText("Iniciar captura");
        btnCaptura.setBackgroundTintList(
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.captura_iniciar))
        );
        tvEstado.setText("Captura detenida, Puntos enviados: " + puntosEnviados);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (detenerServicioEnCurso) {
            Toast.makeText(this, "Servicio de captura detenido", Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(CapturaService.ACTION_ACTUALIZAR_ESTADO);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receptorEstadoServicio, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receptorEstadoServicio, filter);
        }
    }

    @Override
    protected void onStop() {
        unregisterReceiver(receptorEstadoServicio);
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_trayecto);

        etTrayecto = findViewById(R.id.etTrayecto);
        btnCaptura = findViewById(R.id.btnCaptura);
        tvEstado = findViewById(R.id.tvEstado);
        tvUltimaCoordenada = findViewById(R.id.tvUltimaCoordenada);

        usuario = getIntent().getStringExtra("usuario");
        if (usuario == null) {
            usuario = "invitado";
        }

        btnCaptura.setOnClickListener(v -> {
            if (capturando) {
                detenerCaptura();
            } else {
                validarYComenzar();
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (capturando) {
                    Toast.makeText(TrayectoActivity.this,
                            "Detén la captura antes de salir", Toast.LENGTH_SHORT).show();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }
}