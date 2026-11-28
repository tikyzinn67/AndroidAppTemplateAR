package com.ifpr.androidapptemplatear.ui

import androidx.fragment.app.Fragment
import com.ifpr.androidapptemplatear.R
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.ar.core.Config
import io.github.sceneview.ar.ArSceneView
import io.github.sceneview.ar.node.ArModelNode
import io.github.sceneview.ar.node.PlacementMode
import io.github.sceneview.math.Position
import java.io.File
import java.io.IOException

class CameraFragment : Fragment() {

    private lateinit var sceneView: ArSceneView
    private lateinit var modelNode: ArModelNode
    private lateinit var placeButton: ExtendedFloatingActionButton

    private lateinit var sharedViewModel: SharedModelViewModel

    private val CAMERA_PERMISSION_CODE = 1001

    private var currentModelFile = "neutrofilo.glb"

    // NOVO: sistema de pontos
    private var pontos = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        sharedViewModel =
            ViewModelProvider(requireActivity())[SharedModelViewModel::class.java]

        sharedViewModel.selectedModel.observe(viewLifecycleOwner) { path ->
            loadModel(path)
        }

        val view = inflater.inflate(
            R.layout.fragment_camera,
            container,
            false
        )

        sceneView = view.findViewById<ArSceneView>(R.id.sceneView).apply {
            lightEstimationMode = Config.LightEstimationMode.DISABLED
        }

        placeButton = view.findViewById(R.id.place)

        placeButton.setOnClickListener {

            placeModel()

            // NOVO: interação de coleta
            pontos += 10

            Toast.makeText(
                requireContext(),
                "Objeto coletado! Pontos: $pontos",
                Toast.LENGTH_SHORT
            ).show()
        }

        return view
    }


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        checkCameraPermission()
    }


    private fun placeModel() {

        modelNode.anchor()
        modelNode.isEditable = true
        modelNode.isScaleEditable = false

        sceneView.planeRenderer.isVisible = false
    }


    private fun checkCameraPermission() {

        if (ContextCompat.checkSelfPermission(
                requireContext(),
                android.Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            ActivityCompat.requestPermissions(
                requireActivity(),
                arrayOf(android.Manifest.permission.CAMERA),
                CAMERA_PERMISSION_CODE
            )

        } else {
            initAR()
        }
    }


    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (
            requestCode == CAMERA_PERMISSION_CODE &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {

            initAR()

        } else {

            Toast.makeText(
                requireContext(),
                "Permissão de câmera negada",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    private fun initAR() {
        loadModel(currentModelFile)
    }


    private fun loadModel(fileName: String) {

        try {
            sceneView.removeChild(modelNode)
        } catch (e: Exception) {

        }


        modelNode = ArModelNode(
            sceneView.engine,
            PlacementMode.INSTANT
        ).apply {

            loadModelGlbAsync(
                glbFileLocation = getFilePath(
                    requireContext(),
                    fileName
                ),
                centerOrigin = Position(
                    0f,
                    0f,
                    1f
                )

            ) {

                sceneView.planeRenderer.isVisible = true
            }


            isEditable = true
            isScaleEditable = false
        }


        sceneView.addChild(modelNode)
    }


    private fun getFilePath(
        context: Context?,
        fileName: String
    ): String {

        try {

            context?.assets?.open(fileName)?.close()

            return fileName

        } catch (e: IOException) {

            val internalFile =
                File(
                    context?.filesDir,
                    fileName
                )

            if (internalFile.exists()) {

                return Uri.fromFile(internalFile).toString()

            } else {

                return "Arquivo não encontrado: $fileName"
            }
        }
    }

}