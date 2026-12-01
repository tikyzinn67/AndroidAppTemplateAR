package com.ifpr.androidapptemplatear.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import com.ifpr.androidapptemplatear.R
import io.github.sceneview.SceneView
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.ar.node.AnchorNode
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class CameraFragment : Fragment() {

    private enum class Mode {
        CHECKING,
        AR,
        CAMERA,
        STATIC
    }

    companion object {
        private const val AVAILABILITY_TIMEOUT_MS = 4000L
        private const val AR_TIMEOUT_MS = 15000L
        private const val CAMERA_TIMEOUT_MS = 8000L
    }

    private var mode = Mode.CHECKING

    private var container: FrameLayout? = null
    private var placeButton: ExtendedFloatingActionButton? = null
    private var statusText: TextView? = null
    private var hudPanel: LinearLayout? = null
    private var overlay: View? = null

    // Elementos da tela de Game Over
    private var gameOverOverlay: FrameLayout? = null
    private var gameOverScoreText: TextView? = null

    private var sceneView: SceneView? = null
    private var arView: ARSceneView? = null

    private var modelNode: ModelNode? = null
    private var anchorNode: AnchorNode? = null
    private var placementHit: HitResult? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraPreview: Preview? = null

    private var loadJob: Job? = null
    private var availabilityJob: Job? = null
    private var arWatchdogJob: Job? = null
    private var cameraWatchdogJob: Job? = null
    private var battleJob: Job? = null

    private var generation = 0
    private var modelGeneration = 0
    private var pendingAr = false

    private var arTracking = false
    private var cameraStreaming = false

    private var currentModelFile = ""

    private var pontos = 0
    private var poderBatalha = 50
    private var batalhaAtiva = false
    private var batalhaEncerrada = false

    private lateinit var sharedViewModel: SharedModelViewModel

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (container != null) {
                when {
                    !granted -> startPreview(useCamera = false)
                    pendingAr -> startAr()
                    else -> startPreview(useCamera = true)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(
            R.layout.fragment_camera,
            parent,
            false
        )
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        container = view.findViewById(R.id.sceneContainer)
        placeButton = view.findViewById(R.id.place)

        createControls()

        sharedViewModel =
            ViewModelProvider(requireActivity())[
                SharedModelViewModel::class.java
            ]

        val selectedModel = sharedViewModel.selectedModel.value
        if (!selectedModel.isNullOrBlank()) {
            currentModelFile = selectedModel
        }

        sharedViewModel.selectedModel.observe(viewLifecycleOwner) { path ->
            if (!path.isNullOrBlank() && path != currentModelFile) {
                currentModelFile = path
                loadModel()
            }
        }

        placeButton?.setOnClickListener {
            if (mode == Mode.AR && anchorNode == null) {
                placeModel()
                if (anchorNode != null) {
                    placeButton?.text = "Atacar! (50%)"
                }
                return@setOnClickListener
            }

            if (modelNode == null || batalhaEncerrada) {
                return@setOnClickListener
            }

            if (!batalhaAtiva) {
                iniciarBatalha()
            }

            // Aumenta o poder sem dar zoom no modelo
            poderBatalha = (poderBatalha + 10).coerceAtMost(100)

            if (poderBatalha >= 100) {
                finalizarBatalha(venceu = true)
            } else {
                val tela = android.content.Intent(
                    requireContext(), GameOverActivity::class.java
                )
                tela.putExtra("motivo", "O demônio foi mais rápido que você!")
                tela.putExtra("pontos", pontos)
                startActivity(tela)
                requireActivity().finish()
            }
        }

        checkAvailability()
    }

    private fun iniciarBatalha() {
        batalhaAtiva = true
        battleJob?.cancel()

        battleJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive && batalhaAtiva && !batalhaEncerrada) {
                delay(80L)

                if (!batalhaAtiva || batalhaEncerrada) break

                poderBatalha = (poderBatalha - 8).coerceAtLeast(0)

                if (poderBatalha <= 0) {
                    finalizarBatalha(venceu = false)
                } else {
                    atualizarStatusBatalha()
                }
            }
        }
    }

    private fun atualizarStatusBatalha() {
        val barraVoce = "█".repeat(poderBatalha / 10)
        val barraBicho = "░".repeat(10 - (poderBatalha / 10))
        statusText?.text = "Pontos: $pontos | Duelo: [$barraVoce$barraBicho] $poderBatalha%"
        placeButton?.text = "CLIQUE RÁPIDO! ($poderBatalha%)"
        overlay?.bringToFront()
        placeButton?.bringToFront()
    }

    private fun finalizarBatalha(venceu: Boolean) {
        batalhaAtiva = false
        batalhaEncerrada = true
        battleJob?.cancel()

        if (venceu) {
            pontos += 10
            removeModel()
            statusText?.text = "Você eliminou o demonio! +10 pts | Total: $pontos pts"
            placeButton?.apply {
                text = "Vitória! (+10 pts)"
                isEnabled = false
            }
            Toast.makeText(requireContext(), "Você eliminou o demonio! +10 pontos", Toast.LENGTH_SHORT).show()
            overlay?.bringToFront()
            placeButton?.bringToFront()
        } else {
            mostrarGameOver()
        }
    }

    private fun mostrarGameOver() {
        // Esconde a cena 3D e o botão para não vazar na frente da tela de Game Over
        container?.visibility = View.INVISIBLE
        hudPanel?.visibility = View.GONE
        placeButton?.visibility = View.GONE

        gameOverScoreText?.text = "$pontos PONTOS"
        gameOverOverlay?.visibility = View.VISIBLE
        gameOverOverlay?.bringToFront()
    }

    private fun renascer() {
        gameOverOverlay?.visibility = View.GONE
        container?.visibility = View.VISIBLE
        hudPanel?.visibility = View.VISIBLE
        placeButton?.visibility = View.VISIBLE

        pontos = 0
        poderBatalha = 50
        batalhaAtiva = false
        batalhaEncerrada = false

        statusText?.text = "Pontos: 0 | Clique rápido para vencer o duelo!"
        placeButton?.apply {
            text = "Atacar! (50%)"
            isEnabled = modelNode != null
        }

        overlay?.bringToFront()
        placeButton?.bringToFront()
    }

    private fun createControls() {
        val parent = container?.parent as? ViewGroup ?: return

        val layer = FrameLayout(requireContext()).apply {
            elevation = dp(16).toFloat()
        }

        val hudBackground = GradientDrawable().apply {
            setColor(Color.argb(210, 20, 24, 30))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.argb(90, 255, 255, 255))
        }

        val panel = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = hudBackground
        }
        hudPanel = panel

        statusText = TextView(requireContext()).apply {
            text = "Pontos: 0 | Selecione um demônio para lutar!"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(255, 215, 64))
            gravity = Gravity.CENTER
        }

        panel.addView(statusText)

        layer.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
                topMargin = dp(16)
            }
        )

        // Fundo escuro da tela de Game Over
        val gameOverBackdrop = FrameLayout(requireContext()).apply {
            setBackgroundColor(Color.rgb(18, 12, 16))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            elevation = dp(24).toFloat()
        }

        // Cartão central estilizado
        val cardBackground = GradientDrawable().apply {
            setColor(Color.rgb(32, 22, 28))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(2), Color.rgb(220, 53, 69))
        }

        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = cardBackground
            setPadding(dp(28), dp(36), dp(28), dp(36))
            elevation = dp(12).toFloat()
        }

        val iconeMorte = TextView(requireContext()).apply {
            text = "💀"
            textSize = 48f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }

        val tituloGameOver = TextView(requireContext()).apply {
            text = "GAME OVER"
            textSize = 32f
            letterSpacing = 0.08f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(255, 75, 92))
            gravity = Gravity.CENTER
        }

        val subtituloGameOver = TextView(requireContext()).apply {
            text = "O demônio foi mais rápido que você!"
            textSize = 15f
            setTextColor(Color.rgb(210, 210, 220))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
        }

        val scoreBadgeBackground = GradientDrawable().apply {
            setColor(Color.argb(120, 0, 0, 0))
            cornerRadius = dp(12).toFloat()
        }

        val scoreBox = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = scoreBadgeBackground
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }

        val scoreLabel = TextView(requireContext()).apply {
            text = "PONTUAÇÃO FINAL"
            textSize = 11f
            letterSpacing = 0.1f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(160, 165, 175))
            gravity = Gravity.CENTER
        }

        val scoreFinal = TextView(requireContext()).apply {
            text = "0 PONTOS"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(255, 215, 64))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        gameOverScoreText = scoreFinal

        scoreBox.addView(scoreLabel)
        scoreBox.addView(scoreFinal)

        val btnBackground = GradientDrawable().apply {
            setColor(Color.rgb(220, 53, 69))
            cornerRadius = dp(50).toFloat()
        }

        val btnRenascer = Button(requireContext()).apply {
            text = "RENASCER"
            textSize = 16f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            background = btnBackground
            setTextColor(Color.WHITE)
            setPadding(dp(40), dp(14), dp(40), dp(14))
            elevation = dp(6).toFloat()
            setOnClickListener {
                renascer()
            }
        }

        card.addView(iconeMorte)
        card.addView(tituloGameOver)
        card.addView(subtituloGameOver)
        card.addView(
            scoreBox,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(28)
            }
        )
        card.addView(
            btnRenascer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        gameOverBackdrop.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                leftMargin = dp(28)
                rightMargin = dp(28)
            }
        )

        layer.addView(
            gameOverBackdrop,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        gameOverOverlay = gameOverBackdrop
        overlay = layer

        parent.addView(
            layer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        parent.findViewById<View>(R.id.titleImage)?.bringToFront()
        placeButton?.bringToFront()
    }

    private fun isEmulator(): Boolean {
        return Build.FINGERPRINT.startsWith("generic") ||
                Build.FINGERPRINT.startsWith("unknown") ||
                Build.MODEL.contains("google_sdk", ignoreCase = true) ||
                Build.MODEL.contains("Emulator", ignoreCase = true) ||
                Build.MODEL.contains(
                    "Android SDK built for",
                    ignoreCase = true
                ) ||
                Build.PRODUCT.contains("sdk", ignoreCase = true) ||
                Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
                Build.HARDWARE.contains("ranchu", ignoreCase = true)
    }

    private fun checkAvailability() {
        availabilityJob?.cancel()

        if (isEmulator()) {
            requestMode(useAr = false)
            return
        }

        val expected = generation
        var resolved = false

        availabilityJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(AVAILABILITY_TIMEOUT_MS)

            if (
                !resolved &&
                container != null &&
                expected == generation
            ) {
                resolved = true
                requestMode(useAr = false)
            }
        }

        try {
            ArCoreApk.getInstance()
                .checkAvailabilityAsync(requireContext()) { availability ->
                    activity?.runOnUiThread {
                        if (
                            !resolved &&
                            container != null &&
                            expected == generation
                        ) {
                            resolved = true
                            availabilityJob?.cancel()
                            availabilityJob = null

                            val installed =
                                availability ==
                                        ArCoreApk.Availability.SUPPORTED_INSTALLED

                            requestMode(useAr = installed)
                        }
                    }
                }
        } catch (_: Exception) {
            if (
                !resolved &&
                container != null &&
                expected == generation
            ) {
                resolved = true
                availabilityJob?.cancel()
                availabilityJob = null

                requestMode(useAr = false)
            }
        }
    }

    private fun requestMode(useAr: Boolean) {
        pendingAr = useAr

        val permitted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        when {
            !permitted -> {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }

            useAr -> startAr()

            else -> startPreview(useCamera = true)
        }
    }

    private fun startAr() {
        val host = container ?: return

        clearScene()
        mode = Mode.AR

        val expected = generation

        placeButton?.apply {
            text = "Posicionar"
            isEnabled = false
        }

        try {
            val ar = ARSceneView(requireContext())

            arView = ar
            sceneView = ar

            ar.configureSession { _, config ->
                config.planeFindingMode =
                    Config.PlaneFindingMode.HORIZONTAL

                config.lightEstimationMode =
                    Config.LightEstimationMode.DISABLED
            }

            ar.onSessionFailed = {
                host.post {
                    if (
                        container != null &&
                        expected == generation &&
                        mode == Mode.AR
                    ) {
                        startPreview(useCamera = true)
                    }
                }
            }

            ar.onSessionUpdated = { _, frame ->
                if (
                    expected == generation &&
                    mode == Mode.AR
                ) {
                    arTracking =
                        frame.camera.trackingState ==
                                TrackingState.TRACKING

                    if (anchorNode == null && modelNode != null) {
                        placementHit =
                            if (
                                arTracking &&
                                ar.width > 0 &&
                                ar.height > 0
                            ) {
                                frame.hitTest(
                                    ar.width / 2f,
                                    ar.height / 2f
                                ).firstOrNull { hit ->
                                    val plane = hit.trackable as? Plane

                                    plane != null &&
                                            plane.type ==
                                            Plane.Type.HORIZONTAL_UPWARD_FACING &&
                                            plane.isPoseInPolygon(hit.hitPose)
                                }
                            } else {
                                null
                            }

                        val ready = placementHit != null
                        placeButton?.isEnabled = ready
                    }
                }
            }

            ar.lifecycle = viewLifecycleOwner.lifecycle

            host.addView(ar, fullSize())
            overlay?.bringToFront()
            placeButton?.bringToFront()

            startArWatchdog(expected)
            loadModel()

        } catch (_: Exception) {
            startPreview(useCamera = true)
        }
    }

    private fun startArWatchdog(expected: Int) {
        arWatchdogJob?.cancel()

        arWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutTrackingMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)

                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.AR
                ) {
                    return@launch
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle
                    .currentState.isAtLeast(Lifecycle.State.RESUMED)

                if (!resumed || arTracking) {
                    withoutTrackingMs = 0L
                } else {
                    withoutTrackingMs += elapsed
                }

                if (withoutTrackingMs >= AR_TIMEOUT_MS) {
                    startPreview(useCamera = true)
                    return@launch
                }
            }
        }
    }

    private fun startPreview(useCamera: Boolean) {
        val host = container ?: return

        clearScene()

        mode = if (useCamera) Mode.CAMERA else Mode.STATIC

        placeButton?.apply {
            text = "Selecione um modelo"
            isEnabled = false
        }

        host.setBackgroundColor(Color.rgb(45, 55, 65))

        val cameraView = if (useCamera) {
            PreviewView(requireContext()).apply {
                implementationMode =
                    PreviewView.ImplementationMode.COMPATIBLE

                scaleType = PreviewView.ScaleType.FILL_CENTER

                host.addView(this, fullSize())
            }
        } else {
            null
        }

        try {
            val scene = SceneView(
                context = requireContext(),
                isOpaque = !useCamera
            )

            scene.lifecycle = viewLifecycleOwner.lifecycle
            scene.cameraNode.position = Position(0f, 0f, 3f)
            scene.cameraNode.lookAt(Position(0f, 0f, 0f))

            sceneView = scene

            host.addView(scene, fullSize())
            overlay?.bringToFront()
            placeButton?.bringToFront()

            loadModel()

            if (cameraView != null) {
                openCamera(cameraView)
            }
        } catch (_: Exception) {
            statusText?.text = "Não foi possível iniciar a cena 3D."
        }
    }

    private fun openCamera(previewView: PreviewView) {
        val context = context ?: return

        val expected = generation
        val owner = viewLifecycleOwner

        startCameraWatchdog(expected)

        try {
            val future = ProcessCameraProvider.getInstance(context)

            future.addListener({
                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.CAMERA
                ) {
                    return@addListener
                }

                try {
                    val provider = future.get()

                    val selector = when {
                        provider.hasCamera(
                            CameraSelector.DEFAULT_BACK_CAMERA
                        ) -> CameraSelector.DEFAULT_BACK_CAMERA

                        provider.hasCamera(
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        ) -> CameraSelector.DEFAULT_FRONT_CAMERA

                        else -> {
                            startPreview(useCamera = false)
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder().build()

                    preview.setSurfaceProvider(
                        previewView.surfaceProvider
                    )

                    cameraProvider = provider
                    cameraPreview = preview

                    previewView.previewStreamState.observe(owner) { state ->
                        if (
                            expected == generation &&
                            mode == Mode.CAMERA
                        ) {
                            cameraStreaming =
                                state == PreviewView.StreamState.STREAMING
                        }
                    }

                    provider.bindToLifecycle(
                        owner,
                        selector,
                        preview
                    )

                } catch (_: Exception) {
                    if (
                        expected == generation &&
                        container != null
                    ) {
                        startPreview(useCamera = false)
                    }
                }
            }, ContextCompat.getMainExecutor(context))

        } catch (_: Exception) {
            if (
                expected == generation &&
                container != null
            ) {
                startPreview(useCamera = false)
            }
        }
    }

    private fun startCameraWatchdog(expected: Int) {
        cameraWatchdogJob?.cancel()

        cameraWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutCameraMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)

                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.CAMERA
                ) {
                    return@launch
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle
                    .currentState.isAtLeast(Lifecycle.State.RESUMED)

                if (!resumed || cameraStreaming) {
                    withoutCameraMs = 0L
                } else {
                    withoutCameraMs += elapsed
                }

                if (withoutCameraMs >= CAMERA_TIMEOUT_MS) {
                    startPreview(useCamera = false)
                    return@launch
                }
            }
        }
    }

    private fun loadModel() {
        val scene = sceneView ?: return

        gameOverOverlay?.visibility = View.GONE
        container?.visibility = View.VISIBLE
        hudPanel?.visibility = View.VISIBLE
        placeButton?.visibility = View.VISIBLE

        if (currentModelFile.isBlank()) {
            statusText?.text = "Pontos: $pontos | Selecione um demônio para lutar!"
            return
        }

        val location = modelLocation(currentModelFile)

        if (location == null) {
            statusText?.text = "Modelo não encontrado: $currentModelFile"
            return
        }

        battleJob?.cancel()
        loadJob?.cancel()
        removeModel()

        poderBatalha = 50
        batalhaAtiva = false
        batalhaEncerrada = false

        val expected = generation
        val expectedModel = ++modelGeneration
        val isAr = mode == Mode.AR
        val fileName = currentModelFile

        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val instance =
                    scene.modelLoader.loadModelInstance(location)

                if (
                    expected != generation ||
                    expectedModel != modelGeneration ||
                    sceneView !== scene
                ) {
                    return@launch
                }

                if (instance == null) {
                    statusText?.text = "Não foi possível abrir o modelo."
                    return@launch
                }

                val node = ModelNode(
                    modelInstance = instance,
                    scaleToUnits = if (isAr) 0.5f else 1.5f,
                    centerOrigin = Position(0f, 0f, 0f)
                )

                // Mantém o modelo com tamanho fixo (sem zoom ao clicar/tocar)
                node.isEditable = false
                modelNode = node

                if (!isAr) {
                    scene.addChildNode(node)
                    statusText?.text = "Pontos: $pontos | Clique rápido para vencer o duelo!"
                    placeButton?.apply {
                        text = "Atacar! (50%)"
                        isEnabled = true
                    }
                }

            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (
                    expected == generation &&
                    expectedModel == modelGeneration
                ) {
                    statusText?.text = "Erro ao carregar: $fileName"
                }
            }
        }
    }

    private fun placeModel() {
        val ar = arView ?: return
        val hit = placementHit ?: return
        val model = modelNode ?: return

        try {
            val anchor = AnchorNode(
                engine = ar.engine,
                anchor = hit.createAnchor()
            )

            anchor.addChildNode(model)
            ar.addChildNode(anchor)

            anchorNode = anchor
            placementHit = null

            placeButton?.apply {
                text = "Atacar! (50%)"
                isEnabled = true
            }

            statusText?.text = "Pontos: $pontos | Clique rápido para vencer o duelo!"

        } catch (_: Exception) {
            statusText?.text = "Não foi possível posicionar. Tente outra superfície."
        }
    }

    private fun modelLocation(fileName: String): String? {
        val context = context ?: return null

        try {
            context.assets.open(fileName).use { }
            return fileName
        } catch (_: Exception) {
            // Procura no armazenamento interno.
        }

        val file = File(context.filesDir, fileName)

        return if (file.isFile) {
            Uri.fromFile(file).toString()
        } else {
            null
        }
    }

    private fun removeModel() {
        val scene = sceneView

        modelNode?.let { model ->
            runCatching {
                anchorNode?.removeChildNode(model)
                scene?.removeChildNode(model)
                model.destroy()
            }
        }

        modelNode = null

        anchorNode?.let { anchor ->
            runCatching {
                scene?.removeChildNode(anchor)
                anchor.anchor.detach()
                anchor.destroy()
            }
        }

        anchorNode = null
        placementHit = null
    }

    private fun clearScene() {
        generation++
        modelGeneration++

        battleJob?.cancel()
        battleJob = null

        arWatchdogJob?.cancel()
        arWatchdogJob = null

        cameraWatchdogJob?.cancel()
        cameraWatchdogJob = null

        loadJob?.cancel()
        loadJob = null

        cameraPreview?.let { preview ->
            runCatching {
                cameraProvider?.unbind(preview)
            }
        }

        cameraPreview = null
        cameraProvider = null

        arTracking = false
        cameraStreaming = false

        removeModel()

        sceneView?.let { scene ->
            runCatching {
                scene.lifecycle = null
                scene.destroy()
            }
        }

        sceneView = null
        arView = null

        container?.removeAllViews()
    }

    private fun fullSize() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onDestroyView() {
        battleJob?.cancel()
        battleJob = null

        availabilityJob?.cancel()
        availabilityJob = null

        clearScene()

        overlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        overlay = null
        hudPanel = null
        gameOverOverlay = null
        gameOverScoreText = null
        statusText = null
        placeButton = null
        container = null

        pendingAr = false
        mode = Mode.CHECKING

        super.onDestroyView()
    }
}