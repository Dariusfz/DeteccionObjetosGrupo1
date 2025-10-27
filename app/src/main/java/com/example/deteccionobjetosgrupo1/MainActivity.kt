package com.example.deteccionobjetosgrupo1
import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.deteccionobjetosgrupo1.ml.SsdMobilenetV11Metadata1
import org.tensorflow.lite.support.common.FileUtil
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import java.io.IOException
import java.util.*

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var labels: List<String>
    private val colors = listOf<Int>(
        Color.BLUE, Color.GREEN, Color.RED, Color.CYAN, Color.MAGENTA, Color.YELLOW,
        Color.rgb(255, 165, 0), Color.rgb(128, 0, 128), Color.rgb(0, 128, 128), Color.rgb(139, 69, 19)
    )
    private val paint = Paint()
    private lateinit var procesadorImagen: ImageProcessor
    private lateinit var bitmap: Bitmap
    private lateinit var imageView: ImageView
    private lateinit var textureView: TextureView
    private lateinit var tvResultado: TextView
    private lateinit var tvModo: TextView
    private lateinit var btnTiempoReal: Button
    private lateinit var btnGaleria: Button
    private lateinit var btnDetenerTiempoReal: Button

    // Variables para cámara
    private lateinit var camaraDisposi: CameraDevice
    private lateinit var handler: Handler
    private lateinit var cameraManager: CameraManager
    private lateinit var modeloTFLite: SsdMobilenetV11Metadata1

    //Texto a voz
    private lateinit var tts: TextToSpeech
    private var siTextoInicializado = false

    private var modoTiempoReal = false

    private var ultimaDeteccion = 0L
    private val TIEMPO_ESPERA = 3000L

    // procesar imagen desde galeria con una variable que ejecuta una funcion lambda
    private val seleccionarImagenGaleria = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            procesarImagenGaleria(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        iniciarVistas()
        iniciadorTensorFlow()
        iniciarTextoAVoz()
        prepararClicsBotones()
        obtenerPermisos()

        // Mostrar UI inicial al crear la actividad
        mostrarComponentesIniciales()
    }

    private fun iniciarVistas() {
        imageView = findViewById(R.id.imageView)
        textureView = findViewById(R.id.textureView)
        tvResultado = findViewById(R.id.tvResults)
        tvModo = findViewById(R.id.tvMode)
        btnTiempoReal = findViewById(R.id.btnRealtime)
        btnGaleria = findViewById(R.id.btnGallery)
        btnDetenerTiempoReal = findViewById(R.id.btnStopRealtime)
    }

    //inicializamos el modelo tensor flow
    private fun iniciadorTensorFlow() {
        labels = FileUtil.loadLabels(this, "labels.txt")// cargamos el archivo labels.txt que tiene nuestras etiquetas de deteccion
        procesadorImagen = ImageProcessor.Builder()//construimos el procesador de imagenes de la libreria tensorflow lite support
            .add(ResizeOp(300, 300, ResizeOp.ResizeMethod.BILINEAR))//damos el tamaño de la imagen a 300*300
            .build()
        modeloTFLite = SsdMobilenetV11Metadata1.newInstance(this)//creamos una instancia del modelo de deteccion de objetos
    }

    //iniciamos el motor de texto a voz que nos proporciona android

    private fun iniciarTextoAVoz() {
        tts = TextToSpeech(this, this)
    }

    //funcion para preparar los clics de los botones de la interfaz
    private fun prepararClicsBotones() {
        btnTiempoReal.setOnClickListener {//abre el modelo en tiempo real
            iniciarDeteccionTiempoReal()
        }

        btnGaleria.setOnClickListener { //abre galeria para seleccionar imagen
            seleccionarImagenGaleria()
        }

        btnDetenerTiempoReal.setOnClickListener {//detiene el modo tiempo real
            detenerModoTiempoReal()
        }
    }


    //funcion para inicilizar la deteccion de objectos
    private fun iniciarDeteccionTiempoReal() {
        modoTiempoReal = true
        tvModo.text = "Modo Tiempo Real Activado" //cambiar el texto de la etiqueta del modo
        mostrarUITiempoReal()//ejecutamos la funcion para preparar la interfaz de usuario
        configCamara()//preparamos la configuracion de la camara para mostrar el video
        hablar("Modo en tiempo real activado")//habla el mensaje cuando el modo esta activado
    }

    //funcion para detener el modo en tiempo real, la usamos cuando se presiona el boton para detenerlo
    private fun detenerModoTiempoReal() {
        modoTiempoReal = false //pasamos la variable a falso para ya no usarla
        tvModo.text = "Modo: Inactivo" ////cambiar el texto de la etiqueta del modo

        // Cerrar la camara si esta abierta
        try {
            camaraDisposi.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Detener el handler si está activo
        try {
            handler.looper.quit()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        mostrarComponentesIniciales()//ejecutamos la funcion para mostrar la interfaz inicial
        hablar("Modo tiempo real detenido")//habla que se detuvo el modo tiempo real
    }


    //funcion para mostrar la interfaz inical, la cargamos desde el inicio en el oncreate
    private fun mostrarComponentesIniciales() {
        textureView.visibility = View.GONE
        imageView.visibility = View.GONE
        tvResultado.visibility = View.GONE

        // Mostrar solo botones principales, ocultar botón de detener
        btnDetenerTiempoReal.visibility = View.GONE //ocultamos el boton de detener el tiempo real
        btnTiempoReal.visibility = View.VISIBLE
        btnGaleria.visibility = View.VISIBLE
    }

    // funcion para mostrar la interfaz de usuario (UI) en tiempo real
    private fun mostrarUITiempoReal() {
        textureView.visibility = View.VISIBLE //ponemos visible el textureview para mostrar el video de la camara
        imageView.visibility = View.VISIBLE //ponemos visible el imageview para mostrar el video con la deteccion de objetos
        tvResultado.visibility = View.GONE //ocultamos la etiqueta de resultados


        // Mostrar botón de detener y ocultar los demas botones
        btnDetenerTiempoReal.visibility = View.VISIBLE
        btnTiempoReal.visibility = View.GONE
        btnGaleria.visibility = View.GONE
    }

    // funcion para mostrar la interfaz de usuario (UI) de galeria
    private fun mostrarUIGaleria() {
        textureView.visibility = View.GONE //ocultamos el textureview para ocultar el video de la camara
        imageView.visibility = View.VISIBLE //ponemos visible el imageview para mostrar la imagen de la galeria
        tvResultado.visibility = View.VISIBLE //ponemos visible la etiqueta de resultados


        // Mostrar botones principales y ocultar botón de detener
        btnDetenerTiempoReal.visibility = View.GONE
        btnTiempoReal.visibility = View.VISIBLE
        btnGaleria.visibility = View.VISIBLE
    }
//funcion para abrir el selector de imagenes de la galeria
    private fun seleccionarImagenGaleria() {
        modoTiempoReal = false //pasamos la variable a falso para ya no usarla
        tvModo.text = "Modo: Analizando Foto" //agregamos texto a la etiqueta del modo
        seleccionarImagenGaleria.launch("image/*")//abrimos el selector de imagenes de la galeria
    }

    //procesar la imagen seleccionada de la galeria
    private fun procesarImagenGaleria(uri: Uri) {
        try {
            bitmap = MediaStore.Images.Media.getBitmap(contentResolver, uri)//convertimos la imagen en un bitmap
            analizarImagen(bitmap)// analizar la imagen con el modelo de deteccion de objetos
        } catch (e: IOException) {
            e.printStackTrace()
            tvResultado.text = "Error al cargar la imagen" //agregamos texto a la etiqueta si no carga la imagen
        }
    }

    private fun analizarImagen(bitmap: Bitmap) {
        mostrarUIGaleria()//mostramos la interfaz de galeria


        var image = TensorImage.fromBitmap(bitmap)//convertir la imagen a formato tensorflow
        image = procesadorImagen.process(image)//renderizar el tamaño a 300*300


        val salidas = modeloTFLite.process(image)//analizar la imagen y obtener las detecciones
        val ubicaciones = salidas.locationsAsTensorBuffer.floatArray //obtener las coordenadas del objeto detectado
        val clases = salidas.classesAsTensorBuffer.floatArray //clase del objeto (Que tipo de objeto es, persona, perro, etc) del archivo labels.txt
        val nivelConfianza = salidas.scoresAsTensorBuffer.floatArray //obtener la propabilidad del objeto

        val bitmapEditable = bitmap.copy(Bitmap.Config.ARGB_8888, true)// Crear una copia editable del bitmap original para dibujar sobre ella
        val canvas = Canvas(bitmapEditable)// crear un canvas para dibujar rectangulos y texto sobre la imagen viene de android.graphics.Canvas

        //obtenemos las altura y anchura para calcular posiciones
        val h = bitmapEditable.height// alto de la imagen
        val w = bitmapEditable.width// ancho de la imagen

        paint.textSize = h / 20f // pintamos el tamaño del texto
        paint.strokeWidth = h / 100f // configuramos el grosor de las lineas del rectangulo


        val resultado = StringBuilder("Análisis Completado:\n\n")
        var contadorDetecciones = 0

        nivelConfianza.forEachIndexed { index, probabilidad ->
            if (probabilidad > 0.5) {//detectamos solo si la probabilidad es mayor al 50%
                val x = index * 4 // 4 coordenadas del objeto

                //obtener el nombre de la clase del objeto detectado o se pone "objeto" si no se encuentra en el archivo labels.txt
                val nombreClase = labels.getOrNull(clases[index].toInt()) ?: "Objeto"

                paint.color = colors[index % colors.size]//configurar el color del rectangulo
                // dibujar el borde del rectangulo
                paint.style = Paint.Style.STROKE
                //coordenadas de la imagen
                canvas.drawRect(
                    RectF(
                        ubicaciones[x + 1] * w,//izquierda
                        ubicaciones[x] * h, //arriba
                        ubicaciones[x + 3] * w,//derecha
                        ubicaciones[x + 2] * h //abajo
                    ), paint
                )
                paint.style = Paint.Style.FILL //rellenar el texto
                //dibujar el texto con el nombre de la clase y la probabilidad
                val textoEtiqueta = "$nombreClase ${String.format("%.0f", probabilidad * 100)}%"
                //dibujar el texto en la esquina superior izquierda del rectangulo
                canvas.drawText(textoEtiqueta, ubicaciones[x + 1] * w, ubicaciones[x] * h, paint)

                // Agregar a resultados en formato de texto
                resultado.append("• $nombreClase: ${String.format("%.0f", probabilidad * 100)}% de confianza\n")
                contadorDetecciones++//aumentamos el contador de las detecciones

            }
        }
        //si no se detecta objectos con suficiente confianza se muestra este mensaje
        if (contadorDetecciones == 0) {
            resultado.append("No se detectaron objetos, intenta con otra imagen o mejora la iluminación.")
        }

        // Mostrar resultados
        imageView.setImageBitmap(bitmapEditable)
        tvResultado.text = resultado.toString()
    }

    //funcion para el procesamiento en tiempo real con el modelo de tensorflow
    private fun procesoTiempoRealModelo(bitmap: Bitmap) {
        var image = TensorImage.fromBitmap(bitmap)//convertimos el bitmap a formato tensorflow
        image = procesadorImagen.process(image) //renderizamos el tamaño a 300*300

        val salidas = modeloTFLite.process(image)//analizar la imagen y obtener las detecciones
        val ubicaciones = salidas.locationsAsTensorBuffer.floatArray //obtener las coordenadas del objeto detectado
        val clases = salidas.classesAsTensorBuffer.floatArray //clase del objeto (Que tipo de objeto es, persona, perro, etc) del archivo labels.txt
        val nivelConfianza = salidas.scoresAsTensorBuffer.floatArray //obtener la propabilidad del objeto

        val bitmapEditable = bitmap.copy(Bitmap.Config.ARGB_8888, true)// Crear una copia editable del bitmap original para dibujar sobre ella
        val canvas = Canvas(bitmapEditable)// crear un canvas para dibujar rectangulos y texto sobre la imagen viene de android.graphics.Canvas

        //obtenemos las altura y anchura para calcular posiciones
        val h = bitmapEditable.height// alto de la imagen
        val w = bitmapEditable.width// ancho de la imagen

        paint.textSize = h / 20f // pintamos el tamaño del texto
        paint.strokeWidth = h / 110f // configuramos el grosor de las lineas del rectangulo

        val tiempoActual = System.currentTimeMillis()
        val objetosDetectados = mutableListOf<String>()


        nivelConfianza.forEachIndexed { index, confianza ->
            if (confianza > 0.5) {//detectamos solo si la probabilidad es mayor al 50%
                val x = index * 4
                //obtener el nombre de la clase del objeto detectado o se pone "objeto" si no se encuentra en el archivo labels.txt
                val nombreClase = labels.getOrNull(clases[index].toInt()) ?: "Objeto"

                paint.color = colors[index % colors.size]//configurar el color del rectangulo
                // dibujar el borde del rectangulo
                paint.style = Paint.Style.STROKE
                //coordenadas de la imagen
                canvas.drawRect(
                    RectF(
                        ubicaciones[x + 1] * w,//izquierda
                        ubicaciones[x] * h, //arriba
                        ubicaciones[x + 3] * w,//derecha
                        ubicaciones[x + 2] * h //abajo
                    ), paint
                )
                //dibujamos las etiquetas con el nombre y el porcentaje de confianza
                paint.style = Paint.Style.FILL//cambiamos el borde a relleno
                canvas.drawText(
                    "$nombreClase ${String.format("%.0f", confianza * 100)}%",//texto que mostraremos
                    ubicaciones[x + 1] * w, //posicion x horizontal
                    ubicaciones[x] * h,//posicion en y vertical
                    paint
                )

                objetosDetectados.add(nombreClase)//guardamos el objeto detectado en una lista

            }
        }

        //configuramos la frencuencia de la voz, el tiempo que habla
        if (tiempoActual - ultimaDeteccion > TIEMPO_ESPERA && objetosDetectados.isNotEmpty()) {

            val objetosParaHablar = objetosDetectados.distinct().take(3)//preparar los objetos de la lista para hablar maximo 3 objetos
            if (objetosParaHablar.isNotEmpty()) {
                val textoAVoz = "Puedo ver: ${objetosParaHablar.joinToString(", ")}"
                hablar(textoAVoz)//ejecutamos la funcion para hablar
                ultimaDeteccion = tiempoActual//actualizamos el tiempo de la ultima deteccion
            }
        }

        imageView.setImageBitmap(bitmapEditable)//mostramos la imagen con los rectangulos y las etiquetas
    }

//funcion para hablar con el motor de texto a voz
    private fun hablar(texto: String) {
        if (siTextoInicializado) {
            //pasamos el texto a convertir, limpiamos la cola anterior,identificador asistente_vision
            tts.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "asistente_vision")
        }
    }

    //ejecuta automaticamente si se inicia el motor de texto a voz
    override fun onInit(estado: Int) {
        if (estado == TextToSpeech.SUCCESS) {
            val resultado = tts.setLanguage(Locale("es", "ES"))
            if (resultado == TextToSpeech.LANG_MISSING_DATA || resultado == TextToSpeech.LANG_NOT_SUPPORTED) {
                //si el lenguaje no esta soportado usamos ingles por defecto
                tts.setLanguage(Locale.US)
            }
            siTextoInicializado = true //pasamos la variable a true para usarla
            hablar("Deteccion de objetos Grupo 1")//hablamos el mensaje de bienvenida
        }
    }

    //configuramos la camara para poder abrirla
    private fun configCamara() {
        //obtener los servicios del sistema para administrar la camara
        cameraManager = getSystemService(CAMERA_SERVICE) as CameraManager
    //configuarr el listener para detectar cuando esta listo para mostrar el video
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(p0: SurfaceTexture, p1: Int, p2: Int) {
                abrirCamara()
            }
            //se llama cuando cambia el tamaño de la vista, cuando se rota la pantalla
            override fun onSurfaceTextureSizeChanged(p0: SurfaceTexture, p1: Int, p2: Int) {}
            // se llama cuando el textureview se destruye, cuando pasa la app a segundo plano o se cierra
            override fun onSurfaceTextureDestroyed(p0: SurfaceTexture): Boolean {
                return false
            }
            //se llama cuando se actualiza la textura del textureview
            override fun onSurfaceTextureUpdated(p0: SurfaceTexture) {
                if (modoTiempoReal) {//verificar si estamos en tiempo real
                    bitmap = textureView.bitmap!! //obtener el frame actual de la vista
                    procesoTiempoRealModelo(bitmap)//ejecutamos la funcion que maneja el modelo
                }
            }
        }
        // Crear un hilo en segundo plano exclusivo para operaciones de cámara
        // Esto evita bloquear el hilo principal de la interfaz
        val handlerThread = HandlerThread("videoThread")
        handlerThread.start()//iniciar el hilo
        handler = Handler(handlerThread.looper)// Crear un Handler asociado al hilo de la cámara para ejecutar tareas
    }

    //funcion para abrir las camaras del dispositivo
    @SuppressLint("MissingPermission")
    private fun abrirCamara() {
        //abrimos la primera camara del dispositivo
        cameraManager.openCamera(cameraManager.cameraIdList[0], object : CameraDevice.StateCallback() {
            //se llama cuando la camara esta lista para usar
            override fun onOpened(camara: CameraDevice) {
                camaraDisposi = camara //guardamos la referencia de la camara abierta
                // Obtener la superficie donde se mostrará el video
                val superficieCamara = textureView.surfaceTexture
                val superficie = Surface(superficieCamara)
                // Decirle a la cámara que muestre el video en nuestra superficie Textureview
                val solicitudVistaPrevia = camaraDisposi.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                solicitudVistaPrevia.addTarget(superficie) // Decirle a la cámara que muestre el video en nuestra superficie Textureview
                //creamos una sesion para la captura de la imagen
                camaraDisposi.createCaptureSession(listOf(superficie), object : CameraCaptureSession.StateCallback() {
                    //configuramos la captura continua del frame para la deteccion en tiempo real
                    override fun onConfigured(sesion: CameraCaptureSession) {
                        sesion.setRepeatingRequest(solicitudVistaPrevia.build(), null, null)
                    }

                    override fun onConfigureFailed(p0: CameraCaptureSession) {}
                }, handler)
            }

            override fun onDisconnected(p0: CameraDevice) {}
            override fun onError(p0: CameraDevice, p1: Int) {}
        }, handler)
    }

    private fun obtenerPermisos() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 101)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            obtenerPermisos()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        modeloTFLite.close()
        if (siTextoInicializado) {
            tts.stop()
            tts.shutdown()
        }
    }
}