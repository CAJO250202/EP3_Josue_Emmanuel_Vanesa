package com.example.ep2

import android.content.Intent
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var dbHelper: DataBaseHelper
    private lateinit var auth: FirebaseAuth
    private lateinit var googleSignInClient: GoogleSignInClient

    // VISTAS PARA LOGIN Y MODO OSCURO CON SENSOR DE LUZ
    private lateinit var scrollMain: ScrollView
    private lateinit var mainLayout: LinearLayout
    private lateinit var tvTitulo: TextView
    private lateinit var etCorreo: EditText
    private lateinit var etPass: EditText
    private lateinit var btnInicio: Button
    private lateinit var tvOIniciarCon: TextView
    private lateinit var btnGoogle: ImageButton
    private lateinit var btnMicrosoft: ImageButton
    private lateinit var tvNoCuenta: TextView
    private lateinit var tvCrearCuenta: Button
    private lateinit var tvEstadoLuz: TextView

    // SENSOR DE LUZ PARA MODO OSCURO AUTOMÁTICO
    private lateinit var sensorManager: SensorManager
    private var sensorLuz: Sensor? = null
    private var modoOscuroActivo = false
    private val UMBRAL_POCA_LUZ = 20f

    // LAUNCHER PARA PROCESAR EL RESULTADO DE GOOGLE SIGN-IN
    private val googleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account?.idToken
            if (idToken != null) {
                AutenticaFirebase(idToken)
            } else {
                Toast.makeText(this, "No se pudo obtener el token de Google. Revisa Firebase Console", Toast.LENGTH_LONG).show()
            }
        } catch (e: ApiException) {
            Log.e("GoogleAuthError", "ApiException al iniciar sesión con Google. Código: ${e.statusCode}", e)
            when (e.statusCode) {
                12501 -> {
                    // El usuario canceló o cerró la ventana
                }
                12502 -> {
                    // Operación en progreso: limpiar estado
                    googleSignInClient.signOut()
                }
                10 -> {
                    Toast.makeText(this, "Error 10 (DEVELOPER_ERROR): Registrar huella SHA-1 o habilitar Google en Firebase Console", Toast.LENGTH_LONG).show()
                }
                12500 -> {
                    Toast.makeText(this, "Error 12500: Conflicto de paquete o SHA-1 en Firebase", Toast.LENGTH_LONG).show()
                }
                else -> {
                    Toast.makeText(this, "Error de Google (Código ${e.statusCode}): ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        scrollMain = findViewById(R.id.scrollMain)
        mainLayout = findViewById(R.id.main)
        tvTitulo = findViewById(R.id.tvTitulo)
        etCorreo = findViewById(R.id.etCorreo)
        etPass = findViewById(R.id.etPass)
        btnInicio = findViewById(R.id.btninicio)
        tvOIniciarCon = findViewById(R.id.tvOIniciarCon)
        btnGoogle = findViewById(R.id.btnGoogle)
        btnMicrosoft = findViewById(R.id.btnMicrosoft)
        tvNoCuenta = findViewById(R.id.tvNoCuenta)
        tvCrearCuenta = findViewById(R.id.tvCrearCuenta)
        tvEstadoLuz = findViewById(R.id.tvEstadoLuz)

        ViewCompat.setOnApplyWindowInsetsListener(scrollMain) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        dbHelper = DataBaseHelper(this)
        auth = FirebaseAuth.getInstance()

        // INICIALIZAR SENSOR DE LUZ
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        sensorLuz = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

        if (sensorLuz == null) {
            tvEstadoLuz.text = "Sensor de luz no disponible en este dispositivo"
        }

        // CONFIGURAR OPCIONES DE GOOGLE SIGN-IN
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.default_web_client_id))
            .requestEmail()
            .build()

        googleSignInClient = GoogleSignIn.getClient(this, gso)

        // INICIO DE SESIÓN CON BASE DE DATOS LOCAL (SQLITE)
        btnInicio.setOnClickListener {
            val correo = etCorreo.text.toString().trim()
            val pass = etPass.text.toString().trim()

            // Validaciones
            if (correo.isEmpty() || pass.isEmpty()) {
                Toast.makeText(this, "Por favor complete todos los campos", Toast.LENGTH_SHORT).show()
            } else {
                // Validar credenciales en la base de datos
                val esValido = dbHelper.validarUsuario(correo, pass)
                if (esValido) {
                    Toast.makeText(this, "Inicio de sesión exitoso", Toast.LENGTH_SHORT).show()
                    irAHome()
                } else {
                    Toast.makeText(this, "Correo o contraseña incorrectos", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // INICIO DE SESIÓN CON FIREBASE (GOOGLE)
        btnGoogle.setOnClickListener {
            iniciarSesionGoogle()
        }

        // INICIO DE SESIÓN CON FIREBASE (PROVEEDOR ASIGNADO: MICROSOFT)
        btnMicrosoft.setOnClickListener {
            iniciarSesionMicrosoft()
        }

        tvCrearCuenta.setOnClickListener {
            val intent = Intent(this, RegisterActivity::class.java)
            startActivity(intent)
        }
    }

    // MANTENER SESIÓN INICIADA EN FIREBASE (GOOGLE O MICROSOFT)
    override fun onStart() {
        super.onStart()

        // VARIABLE QUE GUARDA EL ESTADO DEL USUARIO ACTUAL
        val usuarioActual = auth.currentUser

        // VALIDAR QUE LA INFORMACION DEL USUARIO ESTA ACTIVA
        if (usuarioActual != null) {
            irAHome()
        }
    }

    // REGISTRAR LISTENER DEL SENSOR DE LUZ AL REANUDAR LA PANTALLA
    override fun onResume() {
        super.onResume()
        sensorLuz?.let {
            sensorManager.registerListener(
                this,
                it,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }
    }

    // DETENER LISTENER DEL SENSOR DE LUZ AL PAUSAR LA PANTALLA
    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    // DETECTAR CAMBIOS EN LA LUZ AMBIENTAL PARA ACTIVAR/DESACTIVAR MODO OSCURO
    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_LIGHT) {
            val nivelLuz = event.values[0]

            if (nivelLuz < UMBRAL_POCA_LUZ) {
                if (!modoOscuroActivo) {
                    modoOscuroActivo = true
                    aplicarModoOscuro(true, nivelLuz)
                } else {
                    tvEstadoLuz.text = "Modo Oscuro activo (Luz: ${nivelLuz.toInt()} lx)"
                }
            } else {
                if (modoOscuroActivo) {
                    modoOscuroActivo = false
                    aplicarModoOscuro(false, nivelLuz)
                } else {
                    tvEstadoLuz.text = "Modo Claro activo (Luz: ${nivelLuz.toInt()} lx)"
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No se requiere acción adicional al cambiar la precisión
    }

    // APLICAR COLORES DE MODO OSCURO O MODO CLARO EN LA PANTALLA DE LOGIN
    private fun aplicarModoOscuro(oscuro: Boolean, nivelLuz: Float) {
        if (oscuro) {
            val fondoOscuro = Color.parseColor("#121212")
            scrollMain.setBackgroundColor(fondoOscuro)
            mainLayout.setBackgroundColor(fondoOscuro)

            tvTitulo.setTextColor(Color.WHITE)
            tvOIniciarCon.setTextColor(Color.parseColor("#CCCCCC"))
            tvNoCuenta.setTextColor(Color.WHITE)
            tvEstadoLuz.setTextColor(Color.parseColor("#AAAAAA"))
            tvEstadoLuz.text = "Modo Oscuro activo (Luz: ${nivelLuz.toInt()} lx)"

            etCorreo.setBackgroundResource(R.drawable.bg_input_box_dark)
            etCorreo.setTextColor(Color.WHITE)
            etCorreo.setHintTextColor(Color.parseColor("#AAAAAA"))

            etPass.setBackgroundResource(R.drawable.bg_input_box_dark)
            etPass.setTextColor(Color.WHITE)
            etPass.setHintTextColor(Color.parseColor("#AAAAAA"))

            btnInicio.setBackgroundResource(R.drawable.bg_input_box_dark)
            btnInicio.setTextColor(Color.WHITE)

            tvCrearCuenta.setBackgroundResource(R.drawable.bg_input_box_dark)
            tvCrearCuenta.setTextColor(Color.WHITE)

            btnGoogle.setBackgroundResource(R.drawable.bg_social_button_dark)
            btnMicrosoft.setBackgroundResource(R.drawable.bg_social_button_dark)
        } else {
            val fondoClaro = Color.parseColor("#FAF5F0")
            scrollMain.setBackgroundColor(fondoClaro)
            mainLayout.setBackgroundColor(fondoClaro)

            tvTitulo.setTextColor(Color.BLACK)
            tvOIniciarCon.setTextColor(Color.parseColor("#555555"))
            tvNoCuenta.setTextColor(Color.BLACK)
            tvEstadoLuz.setTextColor(Color.parseColor("#666666"))
            tvEstadoLuz.text = "Modo Claro activo (Luz: ${nivelLuz.toInt()} lx)"

            etCorreo.setBackgroundResource(R.drawable.bg_input_box)
            etCorreo.setTextColor(Color.parseColor("#333333"))
            etCorreo.setHintTextColor(Color.parseColor("#666666"))

            etPass.setBackgroundResource(R.drawable.bg_input_box)
            etPass.setTextColor(Color.parseColor("#333333"))
            etPass.setHintTextColor(Color.parseColor("#666666"))

            btnInicio.setBackgroundResource(R.drawable.bg_input_box)
            btnInicio.setTextColor(Color.BLACK)

            tvCrearCuenta.setBackgroundResource(R.drawable.bg_input_box)
            tvCrearCuenta.setTextColor(Color.BLACK)

            btnGoogle.setBackgroundResource(R.drawable.bg_social_button)
            btnMicrosoft.setBackgroundResource(R.drawable.bg_social_button)
        }
    }

    // MÉTODO PARA AUTENTICAR CON GOOGLE EN FIREBASE
    private fun AutenticaFirebase(idToken: String) {
        val credencialFirebase = GoogleAuthProvider.getCredential(idToken, null)

        auth.signInWithCredential(credencialFirebase).addOnCompleteListener(this) { inicio ->
            // VALIDAR SI EL INICIO DE SESIÓN ES CORRECTO
            if (inicio.isSuccessful) {
                val usuario = auth.currentUser
                Toast.makeText(this, "Bienvenido ${usuario?.displayName ?: ""}", Toast.LENGTH_SHORT).show()
                irAHome()
            } else {
                val errorDesc = inicio.exception?.localizedMessage ?: "ERROR AL INICIAR CON FIREBASE"
                Log.e("FirebaseError", "Error al autenticar en Firebase", inicio.exception)
                Toast.makeText(this, "Error Firebase: $errorDesc", Toast.LENGTH_LONG).show()
            }
        }
    }

    // MÉTODO PARA INICIAR SESIÓN CON GOOGLE
    private fun iniciarSesionGoogle() {
        btnGoogle.isEnabled = false
        googleSignInClient.signOut().addOnCompleteListener {
            btnGoogle.isEnabled = true
            val signInIntent = googleSignInClient.signInIntent
            googleLauncher.launch(signInIntent)
        }
    }

    // MÉTODO PARA INICIAR SESIÓN CON MICROSOFT MEDIANTE FIREBASE OAUTHPROVIDER
    private fun iniciarSesionMicrosoft() {
        val provider = OAuthProvider.newBuilder("microsoft.com")
        // Permitir elegir cuenta de Microsoft en cada inicio de sesión
        provider.addCustomParameter("prompt", "select_account")

        // Verificar si existe un resultado pendiente de autenticación
        val pendingResultTask = auth.pendingAuthResult
        if (pendingResultTask != null) {
            pendingResultTask
                .addOnSuccessListener { authResult ->
                    val usuario = authResult.user
                    val nombre = usuario?.displayName ?: usuario?.email ?: ""
                    Toast.makeText(this, "Bienvenido $nombre (Microsoft)", Toast.LENGTH_SHORT).show()
                    irAHome()
                }
                .addOnFailureListener { e ->
                    Log.e("MicrosoftAuthError", "Error en resultado pendiente de Microsoft", e)
                    Toast.makeText(this, "Error Microsoft: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
        } else {
            auth.startActivityForSignInWithProvider(this, provider.build())
                .addOnSuccessListener { authResult ->
                    val usuario = authResult.user
                    val nombre = usuario?.displayName ?: usuario?.email ?: ""
                    Toast.makeText(this, "Bienvenido $nombre (Microsoft)", Toast.LENGTH_SHORT).show()
                    irAHome()
                }
                .addOnFailureListener { e ->
                    Log.e("MicrosoftAuthError", "Error al iniciar sesión con Microsoft", e)
                    Toast.makeText(this, "Error Microsoft: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
        }
    }

    // NAVEGAR A LA PANTALLA PRINCIPAL
    private fun irAHome() {
        val intent = Intent(this, HomeActivity::class.java)
        startActivity(intent)
        finish()
    }
}
