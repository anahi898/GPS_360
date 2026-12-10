package mx.edu.uth.gps360;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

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

    public static final String EXTRA_USUARIO = "usuario";
    public static final String EXTRA_TRAYECTO = "trayecto";

    public static final String ACTION_ACTUALIZAR_ESTADO = "mx.edu.uth.gps360.ACTION_ACTUALIZAR_ESTADO";
    public static final String EXTRA_ESTADO_TEXTO = "estado_texto";
    public static final String EXTRA_ULTIMA_COORD = "ultima_coord";
    public static final String EXTRA_PUNTOS_ENVIADOS = "puntos_enviados";
    public static final String EXTRA_SERVICIO_ACTIVO = "servicio_activo";

    private static final String CANAL_ID = "canal_captura_gps_360";
    private static final int NOTIF_ID = 1001;
    private static final long INTERVALO_MS = 10000L;

    private FusedLocationProviderClient clienteUbicacion;
    private LocationRequest locationRequest;
    private LocationCallback locationCallback;

    private String usuario = "invitado";
    private String trayecto = "Trayecto";
    private int puntosEnviados = 0;
    private boolean escuchandoUbicacion = false;

    @Override
    public void onCreate() {
        super.onCreate();
        crearCanalNotificacion();

        clienteUbicacion = LocationServices.getFusedLocationProviderClient(this);
        locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVALO_MS)
                .setMinUpdateIntervalMillis(INTERVALO_MS / 2)
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location ubicacion = locationResult.getLastLocation();
                if (ubicacion != null) {
                    enviarCoordenada(ubicacion.getLatitude(), ubicacion.getLongitude());
                }
            }
        };
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String extraUsuario = intent.getStringExtra(EXTRA_USUARIO);
            String extraTrayecto = intent.getStringExtra(EXTRA_TRAYECTO);

            if (extraUsuario != null && !extraUsuario.trim().isEmpty()) {
                usuario = extraUsuario.trim();
            }
            if (extraTrayecto != null && !extraTrayecto.trim().isEmpty()) {
                trayecto = extraTrayecto.trim();
            }
        }

        puntosEnviados = 0;
        Notification notificacionInicial = construirNotificacion(
                trayecto + " · 0 puntos enviados",
                "Iniciando captura GPS en segundo plano..."
        );

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notificacionInicial, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIF_ID, notificacionInicial);
        }

        iniciarActualizacionesUbicacion();
        notificarActividad("Capturando... esperando la primera coordenada", "Última: --", true);

        return START_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void iniciarActualizacionesUbicacion() {
        boolean fineOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarseOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;

        if (!fineOk && !coarseOk) {
            notificarActividad("Sin permiso de ubicación para capturar", "Última: --", false);
            stopSelf();
            return;
        }

        if (!escuchandoUbicacion) {
            clienteUbicacion.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
            escuchandoUbicacion = true;
        }
    }

    private void enviarCoordenada(double latitud, double longitud) {
        String coordTexto = String.format(java.util.Locale.US, "Ultima: %.7f, %.7f", latitud, longitud);
        notificarActividad("Capturando... puntos enviados: " + puntosEnviados, coordTexto, true);

        WebApiAdapter.getApiService()
                .guardarCoordenada(usuario, trayecto, latitud, longitud)
                .enqueue(new Callback<CoordenadaResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<CoordenadaResponse> call,
                                           @NonNull Response<CoordenadaResponse> response) {
                        CoordenadaResponse body = response.body();
                        if (response.isSuccessful() && body != null && body.isGuardado()) {
                            puntosEnviados++;
                            String textoNotif = trayecto + " · " + puntosEnviados + " puntos enviados";
                            actualizarNotificacion(textoNotif, "Enviando coordenadas en segundo plano");
                            notificarActividad("Capturando... puntos enviados: " + puntosEnviados, coordTexto, true);
                        } else {
                            notificarActividad("El servidor respondio con error (" + response.code() + ")", coordTexto, true);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<CoordenadaResponse> call, @NonNull Throwable t) {
                        notificarActividad("Sin conexion, se reintentara con la siguiente coordenada", coordTexto, true);
                    }
                });
    }

    private void crearCanalNotificacion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel canal = new NotificationChannel(
                    CANAL_ID,
                    "Captura GPS en segundo plano",
                    NotificationManager.IMPORTANCE_LOW
            );
            canal.setDescription("Muestra el estado de la captura de coordenadas GPS");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(canal);
            }
        }
    }

    private Notification construirNotificacion(String titulo, String contenido) {
        return new NotificationCompat.Builder(this, CANAL_ID)
                .setContentTitle(titulo)
                .setContentText(contenido)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void actualizarNotificacion(String titulo, String contenido) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIF_ID, construirNotificacion(titulo, contenido));
        }
    }

    private void notificarActividad(String estadoTexto, String ultimaCoord, boolean activo) {
        Intent intent = new Intent(ACTION_ACTUALIZAR_ESTADO);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_ESTADO_TEXTO, estadoTexto);
        intent.putExtra(EXTRA_ULTIMA_COORD, ultimaCoord);
        intent.putExtra(EXTRA_PUNTOS_ENVIADOS, puntosEnviados);
        intent.putExtra(EXTRA_SERVICIO_ACTIVO, activo);
        sendBroadcast(intent);
    }

    @Override
    public void onDestroy() {
        if (escuchandoUbicacion && clienteUbicacion != null && locationCallback != null) {
            clienteUbicacion.removeLocationUpdates(locationCallback);
            escuchandoUbicacion = false;
        }
        notificarActividad("Captura detenida, Puntos enviados: " + puntosEnviados, null, false);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}