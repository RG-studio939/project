package com.example.dron_test

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

class MainActivity : Activity() {

    private lateinit var videoView: ImageView
    private lateinit var roiOverlayView: RoiOverlayView
    private lateinit var statusText: TextView
    private lateinit var rightControlPanel: LinearLayout

    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnUp: Button
    private lateinit var btnDown: Button
    private lateinit var btnTrackOn: Button
    private lateinit var btnTrackOff: Button
    private lateinit var btnRight: Button
    private lateinit var btnLeft: Button

    private var mjpegReceiver: MjpegReceiver? = null
    private lateinit var udpUpLink: UdpUpLink

    private lateinit var objectDetector: ObjectDetector
    private val processingFrame = AtomicBoolean(false)

    private var latestBitmap: Bitmap? = null

    private var hasTarget = false
    private var autoTrackEnabled = false

    private var pendingTouchInBitmap: PointF? = null

    private var selectedTrackingId: Int? = null
    private var selectedBoxInBitmap: Rect? = null
    private var initialBoxArea = 1f

    private var lastAutoYawCommand = "YAW_STOP"
    private var lastAutoCommandTime = 0L

    companion object {
        private const val PI_IP = "192.168.4.1"
        private const val MJPEG_URL = "http://192.168.4.1:8000/stream.mjpg"
        private const val UDP_PORT = 5005

        private const val CENTER_LEFT_LIMIT = 0.42f
        private const val CENTER_RIGHT_LIMIT = 0.58f
        private const val AUTO_COMMAND_INTERVAL_MS = 200L

        private const val TOO_CLOSE_SCALE = 1.35f
        private const val TOO_FAR_SCALE = 0.70f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        roiOverlayView = findViewById(R.id.roiOverlayView)
        statusText = findViewById(R.id.statusText)
        rightControlPanel = findViewById(R.id.rightControlPanel)

        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnUp = findViewById(R.id.btnUp)
        btnDown = findViewById(R.id.btnDown)
        btnTrackOn = findViewById(R.id.btnTrackOn)
        btnTrackOff = findViewById(R.id.btnTrackOff)
        btnRight = findViewById(R.id.btnRight)
        btnLeft = findViewById(R.id.btnLeft)

        roiOverlayView.bringToFront()
        statusText.bringToFront()
        rightControlPanel.bringToFront()

        udpUpLink = UdpUpLink(
            targetIp = PI_IP,
            targetPort = UDP_PORT
        )

        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .build()

        objectDetector = ObjectDetection.getClient(options)

        setupButtons()
        setupRoiTouch()

        statusText.text =
            "BUTTON FIX + ML TRACKING MODE\n" +
                    "STOP = YAW_STOP + STOP only\n" +
                    "TRACK_OFF is not sent by STOP button"

        startVideo()
    }

    private fun setupRoiTouch() {
        roiOverlayView.setOnTargetTouchListener { centerX, centerY, _ ->
            selectTargetByViewTouch(centerX, centerY)
        }
    }

    private fun selectTargetByViewTouch(viewX: Float, viewY: Float) {
        val bitmap = latestBitmap

        if (bitmap == null) {
            statusText.text = "No video frame yet"
            return
        }

        val point = viewPointToBitmapPoint(
            viewX = viewX,
            viewY = viewY,
            bitmap = bitmap
        )

        if (point == null) {
            statusText.text = "터치 위치가 영상 표시 영역 밖임"
            return
        }

        pendingTouchInBitmap = point
        selectedTrackingId = null
        selectedBoxInBitmap = null
        initialBoxArea = 1f
        hasTarget = false
        autoTrackEnabled = false
        lastAutoYawCommand = "YAW_STOP"

        sendAutoYawCommand("YAW_STOP", force = true)

        statusText.text =
            "TARGET TOUCH RECEIVED\n" +
                    "ML Kit이 터치 지점의 객체를 찾는 중...\n" +
                    "bitmap=(${point.x.toInt()}, ${point.y.toInt()})"
    }

    private fun onFrame(bitmap: Bitmap) {
        latestBitmap = bitmap

        if (processingFrame.get()) {
            return
        }

        processingFrame.set(true)

        val image = InputImage.fromBitmap(bitmap, 0)

        objectDetector.process(image)
            .addOnSuccessListener { objects ->
                handleDetectedObjects(bitmap, objects)
            }
            .addOnFailureListener { e ->
                statusText.post {
                    statusText.text = "ML Kit error\n${e.message}"
                }
            }
            .addOnCompleteListener {
                processingFrame.set(false)
            }
    }

    private fun handleDetectedObjects(
        bitmap: Bitmap,
        objects: List<DetectedObject>
    ) {
        val touchPoint = pendingTouchInBitmap

        if (touchPoint != null) {
            val selected = selectObjectNearTouch(objects, touchPoint, bitmap)

            if (selected != null) {
                val box = selected.boundingBox

                selectedTrackingId = selected.trackingId
                selectedBoxInBitmap = Rect(box)
                initialBoxArea = max(1f, (box.width() * box.height()).toFloat())
                hasTarget = true
                autoTrackEnabled = false
                pendingTouchInBitmap = null

                val rectInView = bitmapRectToViewRect(box, bitmap)

                statusText.post {
                    roiOverlayView.setTrackingBox(rectInView)
                    statusText.text =
                        "TARGET SELECTED BY ML KIT\n" +
                                "trackingId=${selected.trackingId}\n" +
                                "box=${box.width()}x${box.height()}\n" +
                                "TRACK ON을 누르면 자동 yaw 중앙 유지"
                }
            } else {
                statusText.post {
                    statusText.text =
                        "터치 지점 주변 객체를 못 찾음\n" +
                                "얼굴보다 몸통/상반신 중심을 다시 터치해봐"
                }
            }

            return
        }

        if (!hasTarget) {
            return
        }

        val targetObject = findCurrentTarget(objects)

        if (targetObject == null) {
            sendAutoYawCommand("YAW_STOP", force = true)

            statusText.post {
                statusText.text =
                    "TARGET TEMPORARILY LOST\n" +
                            "자동 yaw 정지\n" +
                            "다시 사람 중심을 터치해서 재지정 가능"
            }
            return
        }

        val box = targetObject.boundingBox

        selectedTrackingId = targetObject.trackingId ?: selectedTrackingId
        selectedBoxInBitmap = Rect(box)

        val rectInView = bitmapRectToViewRect(box, bitmap)

        val currentArea = max(1f, (box.width() * box.height()).toFloat())
        val scaleRatio = currentArea / initialBoxArea

        val distanceHint = getDistanceHint(scaleRatio)
        val yawDecision = getYawDecision(box, bitmap.width)

        if (autoTrackEnabled) {
            when (yawDecision) {
                "LEFT" -> sendAutoYawCommand("YAW_LEFT_HOLD", force = false)
                "RIGHT" -> sendAutoYawCommand("YAW_RIGHT_HOLD", force = false)
                "CENTER" -> sendAutoYawCommand("YAW_STOP", force = false)
            }
        }

        statusText.post {
            roiOverlayView.setTrackingBox(rectInView)

            val autoText = if (autoTrackEnabled) {
                "AUTO YAW: ON"
            } else {
                "AUTO YAW: OFF"
            }

            statusText.text =
                "TRACKING PERSON\n" +
                        "$autoText\n" +
                        "yaw=$yawDecision\n" +
                        "trackingId=${targetObject.trackingId}\n" +
                        "scale=${String.format("%.2f", scaleRatio)}\n" +
                        "distance=$distanceHint"
        }
    }

    private fun setupButtons() {
        btnStart.setOnClickListener {
            sendCommand("START")
            statusText.text = "START BUTTON CLICKED\nCMD=START"
        }

        btnStop.setOnClickListener {
            autoTrackEnabled = false
            hasTarget = false
            pendingTouchInBitmap = null
            selectedTrackingId = null
            selectedBoxInBitmap = null
            initialBoxArea = 1f
            roiOverlayView.clearAll()

            sendAutoYawCommand("YAW_STOP", force = true)
            sendCommand("STOP")

            statusText.text =
                "STOP BUTTON CLICKED\n" +
                        "YAW_STOP + STOP SENT\n" +
                        "TRACK_OFF not sent by STOP"
        }

        setupHoldButton(
            button = btnUp,
            startCommand = "UP_START",
            repeatCommand = "UP_HOLD",
            stopCommand = "UP_STOP"
        )

        setupHoldButton(
            button = btnDown,
            startCommand = "DOWN_START",
            repeatCommand = "DOWN_HOLD",
            stopCommand = "DOWN_STOP"
        )

        setupHoldButton(
            button = btnRight,
            startCommand = "YAW_RIGHT_START",
            repeatCommand = "YAW_RIGHT_HOLD",
            stopCommand = "YAW_STOP"
        )

        setupHoldButton(
            button = btnLeft,
            startCommand = "YAW_LEFT_START",
            repeatCommand = "YAW_LEFT_HOLD",
            stopCommand = "YAW_STOP"
        )

        btnTrackOn.setOnClickListener {
            if (hasTarget) {
                autoTrackEnabled = true
                sendCommand("TRACK_ON")
                statusText.text =
                    "TRACK ON BUTTON CLICKED\n" +
                            "AUTO YAW ENABLED\n" +
                            "사람 박스를 화면 중앙에 유지"
            } else {
                statusText.text = "먼저 사람 중심을 터치해서 ML Kit 대상 지정"
            }
        }

        btnTrackOff.setOnClickListener {
            autoTrackEnabled = false
            clearLocalTracking()

            sendAutoYawCommand("YAW_STOP", force = true)
            sendCommand("TRACK_OFF")

            statusText.text =
                "TRACK OFF BUTTON CLICKED\n" +
                        "AUTO YAW stopped\n" +
                        "Pad PERSON box cleared"
        }
    }

    private fun setupHoldButton(
        button: Button,
        startCommand: String,
        repeatCommand: String,
        stopCommand: String
    ) {
        val repeater = HoldCommandRepeater(
            intervalMs = 150L,
            onRepeat = {
                sendCommand(repeatCommand)
            }
        )

        button.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    sendCommand(startCommand)
                    repeater.start()
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    repeater.stop()
                    sendCommand(stopCommand)
                    true
                }

                else -> true
            }
        }
    }

    private fun getYawDecision(box: Rect, bitmapWidth: Int): String {
        val cxRatio = box.centerX() / bitmapWidth.toFloat()

        return when {
            cxRatio < CENTER_LEFT_LIMIT -> "LEFT"
            cxRatio > CENTER_RIGHT_LIMIT -> "RIGHT"
            else -> "CENTER"
        }
    }

    private fun getDistanceHint(scaleRatio: Float): String {
        return when {
            scaleRatio > TOO_CLOSE_SCALE -> "TOO_CLOSE - 후진 필요"
            scaleRatio < TOO_FAR_SCALE -> "TOO_FAR - 전진 필요"
            else -> "OK_DISTANCE"
        }
    }

    private fun sendAutoYawCommand(command: String, force: Boolean) {
        val now = System.currentTimeMillis()

        if (!force) {
            if (command == lastAutoYawCommand && now - lastAutoCommandTime < AUTO_COMMAND_INTERVAL_MS) {
                return
            }

            if (now - lastAutoCommandTime < AUTO_COMMAND_INTERVAL_MS) {
                return
            }
        }

        lastAutoYawCommand = command
        lastAutoCommandTime = now

        sendCommand(command)
    }

    private fun selectObjectNearTouch(
        objects: List<DetectedObject>,
        touchPoint: PointF,
        bitmap: Bitmap
    ): DetectedObject? {
        if (objects.isEmpty()) {
            return null
        }

        val containing = objects.filter { obj ->
            obj.boundingBox.contains(
                touchPoint.x.toInt(),
                touchPoint.y.toInt()
            )
        }

        if (containing.isNotEmpty()) {
            return containing.maxByOrNull { obj ->
                obj.boundingBox.width() * obj.boundingBox.height()
            }
        }

        val maxDistance = min(bitmap.width, bitmap.height) * 0.35f

        return objects.minByOrNull { obj ->
            val box = obj.boundingBox
            val cx = box.centerX().toFloat()
            val cy = box.centerY().toFloat()

            sqrt(
                (cx - touchPoint.x).pow(2) +
                        (cy - touchPoint.y).pow(2)
            )
        }?.takeIf { obj ->
            val box = obj.boundingBox
            val cx = box.centerX().toFloat()
            val cy = box.centerY().toFloat()

            val d = sqrt(
                (cx - touchPoint.x).pow(2) +
                        (cy - touchPoint.y).pow(2)
            )

            d <= maxDistance
        }
    }

    private fun findCurrentTarget(objects: List<DetectedObject>): DetectedObject? {
        if (objects.isEmpty()) {
            return null
        }

        val id = selectedTrackingId

        if (id != null) {
            val sameId = objects.firstOrNull { it.trackingId == id }

            if (sameId != null) {
                return sameId
            }
        }

        val lastBox = selectedBoxInBitmap ?: return null

        return objects.maxByOrNull { obj ->
            iou(lastBox, obj.boundingBox)
        }?.takeIf { obj ->
            iou(lastBox, obj.boundingBox) > 0.10f
        }
    }

    private fun iou(a: Rect, b: Rect): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)

        val interW = max(0, right - left)
        val interH = max(0, bottom - top)
        val interArea = interW * interH

        val aArea = max(1, a.width() * a.height())
        val bArea = max(1, b.width() * b.height())

        return interArea / (aArea + bArea - interArea).toFloat()
    }

    private fun viewPointToBitmapPoint(
        viewX: Float,
        viewY: Float,
        bitmap: Bitmap
    ): PointF? {
        val imageRect = getDisplayedImageRect(bitmap)

        if (!imageRect.contains(viewX, viewY)) {
            return null
        }

        val scale = imageRect.width() / bitmap.width.toFloat()

        val bitmapX = ((viewX - imageRect.left) / scale)
            .coerceIn(0f, bitmap.width - 1f)

        val bitmapY = ((viewY - imageRect.top) / scale)
            .coerceIn(0f, bitmap.height - 1f)

        return PointF(bitmapX, bitmapY)
    }

    private fun bitmapRectToViewRect(
        rect: Rect,
        bitmap: Bitmap
    ): RectF {
        val imageRect = getDisplayedImageRect(bitmap)
        val scale = imageRect.width() / bitmap.width.toFloat()

        return RectF(
            imageRect.left + rect.left * scale,
            imageRect.top + rect.top * scale,
            imageRect.left + rect.right * scale,
            imageRect.top + rect.bottom * scale
        )
    }

    private fun getDisplayedImageRect(bitmap: Bitmap): RectF {
        val viewW = videoView.width.toFloat()
        val viewH = videoView.height.toFloat()

        val bitmapW = bitmap.width.toFloat()
        val bitmapH = bitmap.height.toFloat()

        val scale = min(viewW / bitmapW, viewH / bitmapH)

        val displayedW = bitmapW * scale
        val displayedH = bitmapH * scale

        val left = (viewW - displayedW) / 2f
        val top = (viewH - displayedH) / 2f

        return RectF(
            left,
            top,
            left + displayedW,
            top + displayedH
        )
    }

    private fun clearLocalTracking() {
        hasTarget = false
        autoTrackEnabled = false
        pendingTouchInBitmap = null
        selectedTrackingId = null
        selectedBoxInBitmap = null
        initialBoxArea = 1f
        lastAutoYawCommand = "YAW_STOP"
        roiOverlayView.clearAll()
    }

    private fun startVideo() {
        mjpegReceiver?.stop()

        mjpegReceiver = MjpegReceiver(
            mjpegUrl = MJPEG_URL,
            imageView = videoView,
            statusCallback = { message ->
                runOnUiThread {
                    if (!hasTarget && pendingTouchInBitmap == null) {
                        statusText.text = message
                    }
                }
            },
            frameCallback = { bitmap ->
                onFrame(bitmap)
            }
        )

        mjpegReceiver?.start()
    }

    private fun stopVideo() {
        mjpegReceiver?.stop()
        mjpegReceiver = null
    }

    private fun sendCommand(command: String) {
        udpUpLink.send(command) { result ->
            runOnUiThread {
                if (!hasTarget && pendingTouchInBitmap == null) {
                    statusText.text = result
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        mjpegReceiver?.stop()
        sendAutoYawCommand("YAW_STOP", force = true)
    }

    override fun onResume() {
        super.onResume()

        if (::videoView.isInitialized) {
            startVideo()
        }
    }

    override fun onDestroy() {
        try {
            objectDetector.close()
        } catch (_: Exception) {
        }

        sendAutoYawCommand("YAW_STOP", force = true)
        stopVideo()
        super.onDestroy()
    }
}