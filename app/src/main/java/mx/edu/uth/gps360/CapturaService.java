package mx.edu.uth.gps360;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import mx.edu.uth.gps360.dto.CoordenadaResponse;
import mx.edu.uth.gps360.ws.WebApiAdapter;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;


public class CapturaService extends Service {

    private static final String CANAL_ID = "canal_captura";
    private static final int NOTIFICACION_ID = 1;
    private static final long INTERVALO_MS = 10000;   // una coordenada cada 10 segundos


    public static boolean enEjecucion = false;

    private NotificationManager manager;
    private FusedLocationProviderClient clienteUbicacion;
    private LocationRequest locationRequest;
    private LocationCallback locationCallback;

    private String usuario;
    private String trayecto;
    private int puntosEnviados = 0;


    @Override
    public void onCreate() {
        super.onCreate();
        enEjecucion = true;
        manager = getSystemService(NotificationManager.class);
        crearCanal();


        clienteUbicacion = LocationServices.getFusedLocationProviderClient(this);
        locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVALO_MS)
                .setMinUpdateIntervalMillis(INTERVALO_MS / 2)
                .build();


        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location ubicacion = locationResult.getLastLocation();
                if (ubicacion != null) {
                    guardarCoordenada(ubicacion.getLatitude(), ubicacion.getLongitude());
                }
            }
        };
    }


    @SuppressLint("MissingPermission")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Lee el usuario y el trayecto que mandó la pantalla con putExtra
        if (intent != null) {
            usuario = intent.getStringExtra("usuario");
            trayecto = intent.getStringExtra("trayecto");
        }
        if (usuario == null) usuario = "invitado";
        if (trayecto == null) trayecto = "Sin nombre";
        puntosEnviados = 0;

        // Convierte el servicio en "primer plano" mostrando la notificación.
        // Debe llamarse en los primeros segundos o Android cierra la app.
        Notification notificacion = crearNotificacion();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: hay que indicar el tipo (debe coincidir con el del Manifest)
            startForeground(NOTIFICACION_ID, notificacion,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIFICACION_ID, notificacion);
        }

        // Evita dos capturas simultáneas si se presiona Iniciar dos veces
        clienteUbicacion.removeLocationUpdates(locationCallback);
        clienteUbicacion.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());

        // START_REDELIVER_INTENT: si Android cierra el servicio, lo reinicia entregando el MISMO Intent,
        // así no se pierden el usuario ni el nombre del trayecto (con START_STICKY el Intent llegaría null).
        return START_REDELIVER_INTENT;
    }


    @Override
    public void onDestroy() {
        clienteUbicacion.removeLocationUpdates(locationCallback);
        enEjecucion = false;
        super.onDestroy();
    }


    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }


    private void guardarCoordenada(double latitud, double longitud) {
        WebApiAdapter.getApiService()
                .guardarCoordenada(usuario, trayecto, latitud, longitud)
                .enqueue(new Callback<CoordenadaResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<CoordenadaResponse> call,
                                           @NonNull Response<CoordenadaResponse> response) {
                        CoordenadaResponse body = response.body();
                        if (response.isSuccessful() && body != null && body.isGuardado()) {
                            puntosEnviados++;

                            manager.notify(NOTIFICACION_ID, crearNotificacion());
                        } else {
                            Log.e("CAPTURA", "El servidor respondió con error (" + response.code() + ")");
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<CoordenadaResponse> call, @NonNull Throwable t) {
                        // Sin conexión: se pierde este punto y se reintenta con el siguiente
                        Log.e("CAPTURA", "Sin conexión, se reintentará con la siguiente coordenada", t);
                    }
                });
    }


    private void crearCanal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel canal = new NotificationChannel(
                    CANAL_ID, "Captura de trayecto", NotificationManager.IMPORTANCE_LOW);
            canal.setDescription("Muestra el trayecto mientras se captura en segundo plano");
            manager.createNotificationChannel(canal);
        }
    }
    private Notification crearNotificacion() {

        Intent abrir = new Intent(this, TrayectoActivity.class);
        abrir.putExtra("usuario", usuario);
        PendingIntent pendiente = PendingIntent.getActivity(
                this, 0, abrir, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(this, CANAL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("GPS 360 capturando")
                .setContentText(trayecto + " · " + puntosEnviados + " puntos enviados")
                .setContentIntent(pendiente)
                .setOngoing(true)          // no se puede deslizar para quitarla
                .setOnlyAlertOnce(true)    // no suena cada vez que se actualiza
                .build();
    }
}
