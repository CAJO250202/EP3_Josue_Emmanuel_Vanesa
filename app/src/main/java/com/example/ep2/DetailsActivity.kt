package com.example.ep2

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide

class DetailsActivity : AppCompatActivity() {

    private lateinit var imgDetalleReceta: ImageView
    private lateinit var btnFavorito: ImageButton
    private lateinit var tvTituloDetalle: TextView
    private lateinit var tvTiempoDetalle: TextView
    private lateinit var tvPorcionesDetalle: TextView
    private lateinit var tvResumenDetalle: TextView

    private lateinit var db: DataBaseHelper
    private var recetaFavorita = false

    // ÚNICO CANAL DE NOTIFICACIONES DE LA APLICACIÓN (PARA GUARDADO EN FAVORITOS)
    private val CHANNEL_ID = "canal_favoritos"
    private var idRecetaActual = 0
    private var nombreRecetaActual = "Tu receta"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_details)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.scrollDetails)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        imgDetalleReceta = findViewById(R.id.imgDetalleReceta)
        btnFavorito = findViewById(R.id.btnFavorito)
        tvTituloDetalle = findViewById(R.id.tvTituloDetalle)
        tvTiempoDetalle = findViewById(R.id.tvTiempoDetalle)
        tvPorcionesDetalle = findViewById(R.id.tvPorcionesDetalle)
        tvResumenDetalle = findViewById(R.id.tvResumenDetalle)
        db = DataBaseHelper(this)

        crearCanalNotificaciones()
        mostrarInformacionReceta()
    }

    // MÉTODO PARA MOSTRAR LA INFORMACIÓN DE UNA RECETA
    private fun mostrarInformacionReceta() {
        val idReceta = intent.getIntExtra("ID_RECETA", 0)
        val nombreReceta = intent.getStringExtra("NOMBRE_RECETA") ?: "Receta sin nombre"
        val tiempo = intent.getIntExtra("TIEMPO_RECETA", 0)
        val porciones = intent.getIntExtra("PORCIONES_RECETA", 0)
        val imagen = intent.getStringExtra("IMAGEN_RECETA") ?: ""

        idRecetaActual = idReceta
        nombreRecetaActual = nombreReceta

        tvTituloDetalle.text = nombreReceta
        tvTiempoDetalle.text = "Tiempo: $tiempo min"
        tvPorcionesDetalle.text = "Porciones: $porciones"
        tvResumenDetalle.text = "Receta seleccionada del API de Spoonacular con ID: $idReceta.\nDisfruta preparando este delicioso platillo siguiendo los ingredientes y pasos recomendados."

        if (imagen.isNotEmpty()) {
            Glide.with(this)
                .load(imagen)
                .into(imgDetalleReceta)
        }

        // VERIFICAR SI LA RECETA YA EXISTE COMO FAVORITA EN SQLITE
        if (idReceta != 0) {
            recetaFavorita = db.esFavorito(idReceta)
        }

        actualizarIconoFavorito()

        btnFavorito.setOnClickListener {
            if (recetaFavorita) {
                val eliminar = db.eliminarFavorito(idReceta)

                if (eliminar) {
                    recetaFavorita = false
                    actualizarIconoFavorito()
                    Toast.makeText(this, "Receta $nombreReceta eliminada de favoritos", Toast.LENGTH_SHORT).show()
                }
            } else {
                val guardado = db.guardarRecetaFavorita(
                    recetaId = idReceta,
                    titulo = nombreReceta,
                    tiempo = tiempo,
                    porciones = porciones,
                    imagen = imagen
                )

                if (guardado) {
                    recetaFavorita = true
                    actualizarIconoFavorito()
                    Toast.makeText(this, "Receta $nombreReceta agregada a favoritos", Toast.LENGTH_SHORT).show()
                    verificarPermisosYNotificar(idReceta, nombreReceta)
                } else {
                    Toast.makeText(this, "Receta $nombreReceta ya se encuentra agregada a favoritos", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun actualizarIconoFavorito() {
        if (recetaFavorita) {
            btnFavorito.setImageResource(R.drawable.favorito)
        } else {
            btnFavorito.setImageResource(R.drawable.no_favorito)
        }
    }

    // CREACIÓN DEL ÚNICO CANAL DE NOTIFICACIONES (ANDROID 8.0+)
    private fun crearCanalNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nombreCanal = "Notificaciones de Favoritos"
            val descripcion = "Canal para notificar cuando se guarda una receta en favoritos"
            val importancia = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, nombreCanal, importancia).apply {
                description = descripcion
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    // VERIFICAR PERMISO POST_NOTIFICATIONS EN ANDROID 13+
    private fun verificarPermisosYNotificar(idReceta: Int, nombreReceta: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
            } else {
                mostrarNotificacionFavorito(idReceta, nombreReceta)
            }
        } else {
            mostrarNotificacionFavorito(idReceta, nombreReceta)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 102 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            mostrarNotificacionFavorito(idRecetaActual, nombreRecetaActual)
        }
    }

    // MOSTRAR NOTIFICACIÓN CON ÍCONO Y TEXTO AL GUARDAR FAVORITO
    private fun mostrarNotificacionFavorito(idReceta: Int, nombreReceta: String) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.favorito)
            .setContentTitle("¡Receta guardada en Favoritos!")
            .setContentText("$nombreReceta se ha añadido a tu lista de favoritos.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Se guardó '$nombreReceta' en tus favoritos. Puedes consultarla en cualquier momento desde el menú Favoritos.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        with(NotificationManagerCompat.from(this)) {
            try {
                notify(if (idReceta != 0) idReceta else 1, builder.build())
            } catch (e: SecurityException) {
                e.printStackTrace()
            }
        }
    }
}
