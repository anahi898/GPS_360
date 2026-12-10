package mx.edu.uth.gps360;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

// TrayectoActivity: pantalla de captura. YA NO captura nada: solo pide los permisos,
// inicia CapturaService (que captura en segundo plano) y lo detiene.
public class TrayectoActivity extends AppCompatActivity {

    private EditText etTrayecto;
    private Button btnCaptura;
    private TextView tvEstado;
    private TextView tvUltimaCoordenada;
    private String usuario;
    private String trayecto;

    // Paso 2: respuesta del permiso de notificaciones (Android 13+).
    // Si lo niega, el servicio funciona igual pero no se verá la notificación.
    private final ActivityResultLauncher<String> permisoNotificaciones =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), concedido -> {
                if (!concedido) {
                    Toast.makeText(this,
                            "Sin permiso, la captura funciona pero no verás la notificación",
                            Toast.LENGTH_LONG).show();
                }
                iniciarServicio();
            });

    // Paso 1: respuesta del permiso de ubicación. Sin él NO se puede iniciar el servicio
    // (si se iniciara, la app se cerraría con SecurityException).
    private final ActivityResultLauncher<String[]> permisosLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    resultado -> {
                        if (Boolean.TRUE.equals(resultado.get(Manifest.permission.ACCESS_FINE_LOCATION))) {
                            pedirNotificacionesEIniciar();
                        } else {
                            Toast.makeText(this, "Se necesita el permiso de ubicacion",
                                    Toast.LENGTH_LONG).show();
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_trayecto);

        etTrayecto = findViewById(R.id.etTrayecto);
        btnCaptura = findViewById(R.id.btnCaptura);
        tvEstado = findViewById(R.id.tvEstado);
        tvUltimaCoordenada = findViewById(R.id.tvUltimaCoordenada);

        // El usuario llega desde la pantalla de login: intent.putExtra("usuario", user)
        usuario = getIntent().getStringExtra("usuario");
        if (usuario == null) {
            usuario = "invitado";
        }

        // Un botón con dos funciones: si el servicio está activo detiene; si no, inicia.
        btnCaptura.setOnClickListener(v -> {
            if (CapturaService.enEjecucion) {
                detenerServicio();
            } else {
                validarYComenzar();
            }
        });

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    // onResume: cada vez que la pantalla vuelve a primer plano (por ejemplo, al tocar la notificación)
    // se actualiza el botón según si el servicio sigue capturando o no.
    @Override
    protected void onResume() {
        super.onResume();
        actualizarPantalla(CapturaService.enEjecucion);
    }

    // Revisa el nombre y el permiso de ubicación antes de iniciar
    private void validarYComenzar() {
        trayecto = etTrayecto.getText().toString().trim();
        if (trayecto.isEmpty()) {
            etTrayecto.setError("Escribe el nombre del trayecto");
            return;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            pedirNotificacionesEIniciar();
        } else {
            permisosLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
        }
    }

    // POST_NOTIFICATIONS solo existe en Android 13+ (TIRAMISU); antes no hace falta pedirlo
    private void pedirNotificacionesEIniciar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            permisoNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            iniciarServicio();
        }
    }

    // Inicia el servicio y le manda el usuario y el trayecto con putExtra
    private void iniciarServicio() {
        Intent intent = new Intent(this, CapturaService.class);
        intent.putExtra("usuario", usuario);
        intent.putExtra("trayecto", trayecto);
        ContextCompat.startForegroundService(this, intent);
        // El servicio tarda un instante en crearse, así que se marca la bandera aquí también;
        // si no, onResume podría pintar "Captura detenida" por error.
        CapturaService.enEjecucion = true;
        actualizarPantalla(true);
        Toast.makeText(this, "Captura iniciada", Toast.LENGTH_SHORT).show();
    }

    // stopService dispara onDestroy del servicio, que llama a removeLocationUpdates
    private void detenerServicio() {
        stopService(new Intent(this, CapturaService.class));
        CapturaService.enEjecucion = false;
        actualizarPantalla(false);
        Toast.makeText(this, "Captura detenida", Toast.LENGTH_SHORT).show();
    }

    // Cambia textos, color del botón y bloqueo del nombre según haya o no captura
    private void actualizarPantalla(boolean capturando) {
        etTrayecto.setEnabled(!capturando);
        if (capturando) {
            btnCaptura.setText("Detener captura");
            btnCaptura.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.captura_detener)));
            tvEstado.setText("Capturando en segundo plano");
            tvUltimaCoordenada.setText("Los puntos enviados se ven en la notificación");
        } else {
            btnCaptura.setText("Iniciar captura");
            btnCaptura.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.captura_iniciar)));
            tvEstado.setText("Captura detenida");
            tvUltimaCoordenada.setText("");
        }
    }
}
