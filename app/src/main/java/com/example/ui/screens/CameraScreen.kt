package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ActivityPresets
import com.example.data.model.GpsStatus
import com.example.engine.BeautyFilterEngine
import com.example.ui.FlashOption
import com.example.ui.MainUiState
import com.example.ui.components.GpsStatusChip
import com.example.ui.components.KopnusposEmblemBadge
import com.example.ui.components.LiveStampOverlay
import com.example.ui.theme.CorporateNavy
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassDark
import com.example.ui.theme.GpsAmber
import com.example.ui.theme.PosOrange
import com.example.ui.theme.PosOrangeSoft
import com.example.ui.theme.PureIvory
import com.example.ui.theme.SlateMuted
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@Composable
fun CameraScreen(
    uiState: MainUiState,
    captureFlashTrigger: Int,
    onStartLocation: () -> Unit,
    onStopLocation: () -> Unit,
    onRefreshLocation: () -> Unit,
    onFlipCamera: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenBeautySheet: () -> Unit,
    onOpenStampSheet: () -> Unit,
    onOpenActivitySheet: () -> Unit,
    onOpenVisitSheet: () -> Unit,
    onOpenSecuritySheet: () -> Unit,
    onSelectActivity: (String) -> Unit,
    onOpenProfileTab: () -> Unit,
    onOpenLatestPhoto: () -> Unit,
    onPhotoCaptured: (jpegBytes: ByteArray, rotationDegrees: Int, mirrorHorizontally: Boolean) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraUnavailable by remember { mutableStateOf(false) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasCameraPermission = grants[Manifest.permission.CAMERA] == true
        hasLocationPermission = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (hasLocationPermission) {
            onStartLocation()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission || !hasLocationPermission) {
            val missing = buildList {
                if (!hasCameraPermission) add(Manifest.permission.CAMERA)
                if (!hasLocationPermission) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            }
            permissionsLauncher.launch(missing.toTypedArray())
        } else {
            onStartLocation()
        }
    }

    DisposableEffect(lifecycleOwner, hasLocationPermission) {
        if (hasLocationPermission) onStartLocation()
        onDispose { onStopLocation() }
    }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            onRequestPermissions = {
                permissionsLauncher.launch(
                    arrayOf(
                        Manifest.permission.CAMERA,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            },
            onOpenSettings = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            },
            modifier = modifier,
        )
        return
    }

    // Live camera state
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var beautyPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isComparingOriginal by remember { mutableStateOf(false) }
    var focusTapPoint by remember { mutableStateOf<Offset?>(null) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var countdownRemaining by remember { mutableStateOf(0) }

    val latestBeauty by rememberUpdatedState(uiState.beauty)
    val latestIsFront by rememberUpdatedState(uiState.isFrontCamera)
    val latestComparing by rememberUpdatedState(isComparingOriginal)
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            analyzerExecutor.shutdown()
            captureExecutor.shutdown()
        }
    }

    LaunchedEffect(captureFlashTrigger) {
        if (captureFlashTrigger > 0) {
            showShutterFlash = true
            delay(130L)
            showShutterFlash = false
        }
    }

    LaunchedEffect(focusTapPoint) {
        if (focusTapPoint != null) {
            delay(900L)
            focusTapPoint = null
        }
    }

    val performCapture: () -> Unit = {
        val cap = imageCapture
        if (cap != null && !uiState.isCapturing && !cameraUnavailable) {
            if (uiState.stamp.shutterFeedback) {
                val hapticConst = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.VIRTUAL_KEY
                }
                view.performHapticFeedback(hapticConst)
                vibrateShort(context)
            }
            cap.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        val rotation = image.imageInfo.rotationDegrees
                        image.close()
                        onPhotoCaptured(bytes, rotation, uiState.isFrontCamera)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        onCameraError(exception.localizedMessage ?: "Gagal mengambil foto")
                    }
                },
            )
        }
    }

    LaunchedEffect(countdownRemaining) {
        if (countdownRemaining > 0) {
            delay(1_000L)
            val next = countdownRemaining - 1
            countdownRemaining = next
            if (next == 0) {
                performCapture()
            } else if (uiState.stamp.shutterFeedback) {
                vibrateShort(context)
            }
        }
    }

    // Keep flash mode synced
    LaunchedEffect(uiState.flashMode, imageCapture) {
        imageCapture?.flashMode = when (uiState.flashMode) {
            FlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashOption.ON -> ImageCapture.FLASH_MODE_ON
            FlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
        }
    }

    // Bind / rebind CameraX when facing or configured resolution changes or preview mounts
    LaunchedEffect(previewViewRef, uiState.isFrontCamera, uiState.photoQuality.resolution) {
        val pv = previewViewRef ?: return@LaunchedEffect
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    val preferred = if (uiState.isFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val fallback = if (uiState.isFrontCamera) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    val selector = when {
                        provider.hasCamera(preferred) -> preferred
                        provider.hasCamera(fallback) -> fallback
                        else -> {
                            cameraUnavailable = true
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = pv.surfaceProvider
                    }

                    val captureStrategy = if (uiState.photoQuality.resolution == com.example.data.model.PhotoResolutionOption.MAX_DEVICE) {
                        ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
                    } else {
                        val edge = uiState.photoQuality.resolution.maxEdgePx
                        ResolutionStrategy(
                            Size(edge, edge),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                        )
                    }
                    val captureResolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(captureStrategy)
                        .build()

                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setResolutionSelector(captureResolutionSelector)
                        .setJpegQuality(uiState.photoQuality.safeJpegQuality)
                        .setFlashMode(
                            when (uiState.flashMode) {
                                FlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
                                FlashOption.ON -> ImageCapture.FLASH_MODE_ON
                                FlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
                            },
                        )
                        .build()

                    val analysisSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(480, 640),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                    analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                        try {
                            val beauty = latestBeauty
                            if (beauty.isEnabled && !latestComparing) {
                                val raw = imageProxy.toBitmapSafe()
                                if (raw != null) {
                                    val oriented = rotateAndMirror(
                                        bitmap = raw,
                                        rotationDegrees = imageProxy.imageInfo.rotationDegrees,
                                        mirror = latestIsFront,
                                    )
                                    if (oriented !== raw) raw.recycle()
                                    val filtered = BeautyFilterEngine.applyBeauty(
                                        source = oriented,
                                        settings = beauty,
                                        maxDimension = 420,
                                    )
                                    if (filtered !== oriented) oriented.recycle()
                                    beautyPreviewBitmap = filtered
                                }
                            } else if (beautyPreviewBitmap != null) {
                                beautyPreviewBitmap = null
                            }
                        } catch (_: Exception) {
                            // Keep stream alive
                        } finally {
                            imageProxy.close()
                        }
                    }

                    provider.unbindAll()
                    boundCamera = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        capture,
                        analysis,
                    )
                    imageCapture = capture
                    cameraUnavailable = false
                } catch (e: Exception) {
                    cameraUnavailable = true
                    onCameraError(e.localizedMessage ?: "Kamera tidak dapat dimulai")
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
    ) {
        // Top HUD bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable {
                        if (uiState.gps.status == GpsStatus.LOCATION_DISABLED) {
                            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        } else if (!hasLocationPermission) {
                            permissionsLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        } else {
                            onOpenSecuritySheet()
                        }
                    }
                    .testTag("gps_status_pill"),
            ) {
                GpsStatusChip(gps = uiState.gps)
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.gps_refresh_cd),
                    tint = PureIvory.copy(alpha = 0.8f),
                    modifier = Modifier.size(16.dp),
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onCycleTimer,
                    modifier = Modifier.testTag("timer_toggle_button"),
                ) {
                    val tIcon = when (uiState.timerOption) {
                        com.example.data.model.TimerOption.OFF -> Icons.Rounded.TimerOff
                        com.example.data.model.TimerOption.THREE -> Icons.Rounded.Timer3
                        com.example.data.model.TimerOption.FIVE -> Icons.Rounded.Timer
                    }
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = tIcon,
                            contentDescription = "Timer kamera",
                            tint = if (uiState.timerOption == com.example.data.model.TimerOption.OFF) PureIvory else PosOrange,
                        )
                        if (uiState.timerOption == com.example.data.model.TimerOption.FIVE) {
                            Text(
                                text = "5",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = PureIvory,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .clip(CircleShape)
                                    .background(PosOrange)
                                    .padding(horizontal = 3.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onCycleFlash,
                    modifier = Modifier.testTag("flash_toggle_button"),
                ) {
                    val icon = when (uiState.flashMode) {
                        FlashOption.OFF -> Icons.Rounded.FlashOff
                        FlashOption.ON -> Icons.Rounded.FlashOn
                        FlashOption.AUTO -> Icons.Rounded.FlashAuto
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = stringResource(R.string.action_flash),
                        tint = if (uiState.flashMode == FlashOption.OFF) PureIvory else PosOrange,
                    )
                }
                IconButton(
                    onClick = onToggleGrid,
                    modifier = Modifier.testTag("grid_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (uiState.stamp.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                        contentDescription = stringResource(R.string.action_grid),
                        tint = if (uiState.stamp.showGrid) PosOrange else PureIvory,
                    )
                }
                IconButton(
                    onClick = onOpenStampSheet,
                    modifier = Modifier.testTag("stamp_style_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = stringResource(R.string.action_stamp_style),
                        tint = PureIvory,
                    )
                }
            }
        }

        // Camera Viewfinder frame
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(CorporateNavy)
                .border(1.5.dp, PosOrange.copy(alpha = 0.50f), RoundedCornerShape(24.dp))
                .pointerInput(boundCamera, previewViewRef) {
                    detectTapGestures { offset ->
                        val cam = boundCamera ?: return@detectTapGestures
                        val pv = previewViewRef ?: return@detectTapGestures
                        focusTapPoint = offset
                        val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(point).build()
                        cam.cameraControl.startFocusAndMetering(action)
                    }
                },
        ) {
            if (cameraUnavailable) {
                CameraUnavailableCard(
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            previewViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                // Real-time processed clean-face beauty overlay
                val liveFiltered = beautyPreviewBitmap
                if (uiState.beauty.isEnabled && !isComparingOriginal && liveFiltered != null) {
                    Image(
                        bitmap = liveFiltered.asImageBitmap(),
                        contentDescription = "Pratinjau efek wajah bersih",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Optional 3x3 Rule-of-thirds grid
            if (uiState.stamp.showGrid) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeColor = Color.White.copy(alpha = 0.28f)
                    val w = size.width
                    val h = size.height
                    drawLine(strokeColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1.dp.toPx())
                    drawLine(strokeColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = 1.dp.toPx())
                    drawLine(strokeColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1.dp.toPx())
                    drawLine(strokeColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = 1.dp.toPx())
                }
            }

            // Tap focus indicator ring
            focusTapPoint?.let { pt ->
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = PosOrange,
                        radius = 30.dp.toPx(),
                        center = pt,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }

            // Subtle Kopnuspos top-left corner badge when not overlapping stamp
            if (uiState.stamp.showLogo && uiState.stamp.position != com.example.data.model.StampPosition.TOP_LEFT) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(GlassDark)
                        .border(1.dp, GlassBorder, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KopnusposEmblemBadge(sizeDp = 18)
                    Text(
                        text = "KOPNUSPOS",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = PureIvory,
                        letterSpacing = 0.8.sp,
                    )
                }
            }

            // Hold-to-compare raw original badge (top-right inside viewfinder)
            if (uiState.beauty.isEnabled) {
                Surface(
                    shape = CircleShape,
                    color = if (isComparingOriginal) PosOrange else GlassDark,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .minimumInteractiveComponentSize()
                        .border(1.dp, GlassBorder, CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isComparingOriginal = true
                                    tryAwaitRelease()
                                    isComparingOriginal = false
                                },
                            )
                        }
                        .testTag("beauty_compare_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compare,
                            contentDescription = stringResource(R.string.action_hold_compare),
                            tint = PureIvory,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (isComparingOriginal) "Asli" else "Tahan: Asli",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PureIvory,
                        )
                    }
                }
            }

            // Live Kopnuspos Timestamp + GPS + Employee Stamp Overlay
            LiveStampOverlay(
                timestampMillis = uiState.currentTimeMillis,
                gps = uiState.gps,
                profile = uiState.profile,
                activityNote = uiState.activeActivityNote,
                visitInfo = uiState.visitInfo,
                geofence = uiState.geofenceEvaluation,
                preferences = uiState.stamp,
                onEditProfileClick = onOpenProfileTab,
                modifier = Modifier.fillMaxSize(),
            )

            // Animated countdown overlay when timer active
            if (countdownRemaining > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DeepObsidian.copy(alpha = 0.45f))
                        .clickable { countdownRemaining = 0 }
                        .testTag("timer_countdown_overlay"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$countdownRemaining",
                            fontSize = 86.sp,
                            fontWeight = FontWeight.Bold,
                            color = PosOrange,
                        )
                        Text(
                            text = "Ketuk untuk batal",
                            style = MaterialTheme.typography.labelMedium,
                            color = PureIvory,
                        )
                    }
                }
            }

            // Capture flash overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = showShutterFlash,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.78f)),
                )
            }

            // Processing overlay while beautifying & burning stamp
            if (uiState.isCapturing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DeepObsidian.copy(alpha = 0.58f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CorporateNavy,
                        modifier = Modifier.border(1.dp, GlassBorder, RoundedCornerShape(16.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                color = PosOrange,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = stringResource(R.string.processing_photo),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PureIvory,
                            )
                        }
                    }
                }
            }
        }

        // Bottom Controls Dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Activity quick chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActivityPresets.items.forEach { preset ->
                    val active = uiState.activeActivityNote == preset
                    Surface(
                        shape = CircleShape,
                        color = if (active) PosOrange else CorporateNavy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .border(
                                1.dp,
                                if (active) PosOrange else GlassBorder,
                                CircleShape,
                            )
                            .clip(CircleShape)
                            .clickable { onSelectActivity(preset) },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Text(
                                text = preset,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = PureIvory,
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = CorporateNavy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(34.dp)
                        .border(1.dp, GlassBorder, CircleShape)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenActivitySheet)
                        .testTag("custom_activity_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "Catatan khusus",
                            tint = PosOrangeSoft,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Lainnya",
                            fontSize = 11.5.sp,
                            color = PureIvory,
                        )
                    }
                }
            }

            // Beauty + Employee Quick Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.beauty.isEnabled) PosOrange.copy(alpha = 0.22f) else CorporateNavy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .border(
                            1.dp,
                            if (uiState.beauty.isEnabled) PosOrange else GlassBorder,
                            RoundedCornerShape(12.dp),
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenBeautySheet)
                        .testTag("open_beauty_sheet_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = stringResource(R.string.action_beauty),
                            tint = if (uiState.beauty.isEnabled) PosOrange else SlateMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.beauty.isEnabled) {
                                "Wajah ${uiState.beauty.preset.label} ${uiState.beauty.overallPercent}%"
                            } else {
                                "Wajah Asli"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PureIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.visitInfo.hasContent) PosOrange.copy(alpha = 0.22f) else CorporateNavy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .border(
                            1.dp,
                            if (uiState.visitInfo.hasContent) PosOrange else GlassBorder,
                            RoundedCornerShape(12.dp),
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenVisitSheet)
                        .testTag("open_visit_sheet_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assignment,
                            contentDescription = "Form Kunjungan",
                            tint = if (uiState.visitInfo.hasContent) PosOrange else SlateMuted,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (uiState.visitInfo.customerName.isNotBlank()) {
                                uiState.visitInfo.customerName
                            } else if (uiState.visitInfo.hasContent) {
                                uiState.visitInfo.status.label
                            } else {
                                "Kunjungan"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PureIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.profile.hasValidName) CorporateNavy else GpsAmber.copy(alpha = 0.18f),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .border(
                            1.dp,
                            if (uiState.profile.hasValidName) GlassBorder else GpsAmber,
                            RoundedCornerShape(12.dp),
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenProfileTab)
                        .testTag("quick_profile_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = if (uiState.profile.hasValidName) {
                                uiState.profile.name
                            } else {
                                "Atur Nama"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (uiState.profile.hasValidName) PureIvory else GpsAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Shutter Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Latest captured thumbnail
                val latest = uiState.latestPhoto
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CorporateNavy)
                        .border(1.5.dp, GlassBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenLatestPhoto)
                        .testTag("latest_photo_thumbnail"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (latest != null) {
                        AsyncImage(
                            model = Uri.parse(latest.mediaUri),
                            contentDescription = "Foto terakhir",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = stringResource(R.string.nav_gallery),
                            tint = SlateMuted,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                // Primary Shutter Button
                val shutterScale by animateFloatAsState(
                    targetValue = if (uiState.isCapturing) 0.9f else 1f,
                    animationSpec = spring(dampingRatio = 0.6f),
                    label = "shutter_scale",
                )
                val isFakeBlocked = uiState.stamp.strictAntiFakeGps && uiState.gps.security.isBlocked
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .scale(shutterScale)
                        .clip(CircleShape)
                        .border(4.dp, if (isFakeBlocked) Color(0xFFEF4444) else PosOrange, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isFakeBlocked) Color(0xFFEF4444).copy(alpha = 0.25f) else PureIvory)
                        .clickable(enabled = !uiState.isCapturing && !cameraUnavailable) {
                            if (countdownRemaining > 0) {
                                countdownRemaining = 0
                            } else if (uiState.timerOption.seconds > 0) {
                                countdownRemaining = uiState.timerOption.seconds
                            } else {
                                performCapture()
                            }
                        }
                        .testTag("shutter_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (uiState.isCapturing) {
                        CircularProgressIndicator(
                            color = PosOrange,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Switch Camera button
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(CorporateNavy)
                        .border(1.5.dp, GlassBorder, CircleShape)
                        .clickable(onClick = onFlipCamera)
                        .testTag("switch_camera_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = stringResource(R.string.action_switch_camera),
                        tint = PureIvory,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPermissionGate(
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_camera_permission_1798538806765)
    } else null

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian)
            .statusBarsPadding()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AsyncImage(
            model = R.drawable.img_camera_permission_1798538806765,
            contentDescription = "Ilustrasi izin kamera dan GPS",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = 220.dp)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(28.dp)),
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.perm_camera_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PureIvory,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.perm_camera_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = PosOrange),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .height(52.dp)
                .testTag("grant_permissions_button"),
        ) {
            Text(stringResource(R.string.perm_grant_button), fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .height(48.dp)
                .testTag("open_app_settings_button"),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = null, tint = PureIvory, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.perm_open_settings), color = PureIvory)
        }
    }
}

@Composable
private fun CameraUnavailableCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Cameraswitch,
            contentDescription = null,
            tint = SlateMuted,
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = stringResource(R.string.camera_init_failed),
            style = MaterialTheme.typography.titleMedium,
            color = PureIvory,
            textAlign = TextAlign.Center,
        )
    }
}

private fun ImageProxy.toBitmapSafe(): Bitmap? {
    return try {
        val plane = planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val bitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride,
            height,
            Bitmap.Config.ARGB_8888,
        )
        plane.buffer.rewind()
        bitmap.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) bitmap
        else Bitmap.createBitmap(bitmap, 0, 0, width, height).also { bitmap.recycle() }
    } catch (_: Exception) {
        null
    }
}

private fun rotateAndMirror(bitmap: Bitmap, rotationDegrees: Int, mirror: Boolean): Bitmap {
    if (rotationDegrees == 0 && !mirror) return bitmap
    val matrix = Matrix().apply {
        if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
        if (mirror) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private fun vibrateShort(context: Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator.vibrate(
                VibrationEffect.createOneShot(35L, VibrationEffect.DEFAULT_AMPLITUDE),
            )
        } else {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(35L, VibrationEffect.DEFAULT_AMPLITUDE),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(35L)
            }
        }
    }
}
