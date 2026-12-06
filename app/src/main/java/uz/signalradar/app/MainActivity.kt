package uz.signalradar.app

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uz.signalradar.app.databinding.ActivityMainBinding
import uz.signalradar.app.engine.CompassTracker
import uz.signalradar.app.engine.SignalMonitor
import uz.signalradar.app.engine.SpeedProbe
import uz.signalradar.app.engine.WalkTracker
import uz.signalradar.app.model.HeatmapSample
import uz.signalradar.app.model.NetworkMode
import uz.signalradar.app.model.RoomSpot
import uz.signalradar.app.model.SignalReading
import uz.signalradar.app.model.SignalUtils
import uz.signalradar.app.storage.SpotRepository
import uz.signalradar.app.ui.SpotAdapter
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var signalMonitor: SignalMonitor
    private lateinit var compassTracker: CompassTracker
    private lateinit var walkTracker: WalkTracker
    private lateinit var spotRepository: SpotRepository
    private lateinit var spotAdapter: SpotAdapter

    private var selectedMode: NetworkMode = NetworkMode.AUTO
    private var latestReading: SignalReading? = null
    private var currentAzimuth: Int = 0
    private var isScanningSpot: Boolean = false
    private var isWalkScanning: Boolean = false
    private var soundRadarEnabled: Boolean = false
    private var guidingSpot: RoomSpot? = null
    private var guidingWalkTarget: HeatmapSample? = null

    private var spots = mutableListOf<RoomSpot>()
    private var monitorJob: Job? = null
    private var soundJob: Job? = null
    private var toneGenerator: ToneGenerator? = null
    private var lastLockVibrateMs: Long = 0L

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionBanner()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        signalMonitor = SignalMonitor(this)
        spotRepository = SpotRepository(this)
        compassTracker = CompassTracker(this) { deg ->
            currentAzimuth = deg
            runOnUiThread {
                val reading = latestReading
                binding.radarView.updateLive(
                    azimuth = deg,
                    score = reading?.score ?: 0,
                    dbm = reading?.dbm ?: -120,
                    recordSector = reading?.isAvailable == true
                )
                binding.walkHeatmapView.setLivePose(walkTracker.posX, walkTracker.posY, deg)
                updateCompassTexts()
                updateGuidanceStatus()
            }
        }

        walkTracker = WalkTracker(
            context = this,
            getAzimuthDeg = { currentAzimuth },
            onPositionMoved = { x, y, _ ->
                runOnUiThread {
                    binding.walkHeatmapView.setLivePose(x, y, currentAzimuth)
                    if (isWalkScanning) {
                        recordWalkSample(x, y)
                    }
                    updateGuidanceStatus()
                }
            }
        )

        setupUi()
        loadSpots()
        updatePermissionBanner()

        if (!signalMonitor.hasPermissions()) {
            requestRequiredPermissions()
        }
    }

    private fun setupUi() {
        spotAdapter = SpotAdapter(
            onGuideClick = { spot ->
                if (guidingSpot?.id == spot.id) {
                    stopGuidance()
                } else {
                    startGuidance(spot)
                }
            },
            onDeleteClick = { spot ->
                spots.removeAll { it.id == spot.id }
                if (guidingSpot?.id == spot.id) stopGuidance()
                spotRepository.saveAll(spots)
                refreshSpotsUi()
            }
        )

        binding.rvSpots.layoutManager = LinearLayoutManager(this)
        binding.rvSpots.adapter = spotAdapter

        binding.toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            selectedMode = when (checkedId) {
                R.id.btnModeCellular -> NetworkMode.CELLULAR
                R.id.btnModeWifi -> NetworkMode.WIFI
                else -> NetworkMode.AUTO
            }
            binding.radarView.clearSectors()
        }

        binding.btnGrantPermission.setOnClickListener {
            requestRequiredPermissions()
        }

        binding.btnResetRadar.setOnClickListener {
            binding.radarView.clearSectors()
            binding.tvBestDirectionLive.text = "Eng kuchli yo'nalish: sekin 360° aylaning..."
        }

        binding.btnSoundToggle.setOnClickListener {
            soundRadarEnabled = !soundRadarEnabled
            binding.btnSoundToggle.text = if (soundRadarEnabled) "🔊 Yoqilgan" else "🔇 O'chiq"
            if (soundRadarEnabled) startSoundRadar() else stopSoundRadar()
        }

        binding.btnStopGuidance.setOnClickListener {
            stopGuidance()
        }

        binding.btnWalkScanToggle.setOnClickListener {
            if (isWalkScanning) {
                stopWalkScan()
            } else {
                startWalkScan()
            }
        }

        binding.btnWalkClear.setOnClickListener {
            stopWalkScan()
            stopGuidance()
            walkTracker.reset()
            binding.walkHeatmapView.clearAll()
            binding.btnNavigateBestGreen.visibility = View.GONE
            binding.tvWalkStats.text = "🟢 Yashil (zo'r): 0%   •   🔴 Qizil (rasvo): 0%   •   👣 0 qadam"
            binding.tvWalkHint.text = "Skanerlashni bosing va uyingizni aylanib chiqing — ilova yashil (zo'r) va qizil (rasvo) joylarni avtomatik chizadi."
        }

        binding.btnNavigateBestGreen.setOnClickListener {
            val best = binding.walkHeatmapView.getBestSample()
            if (best != null) {
                startWalkGuidance(best)
            }
        }

        binding.walkHeatmapView.onMapTappedWorld = { wx, wy ->
            if (isWalkScanning) {
                walkTracker.setPosition(wx, wy)
                binding.walkHeatmapView.setLivePose(wx, wy, currentAzimuth)
                recordWalkSample(wx, wy)
            } else {
                val nearest = binding.walkHeatmapView.findNearestSample(wx, wy)
                if (nearest != null) {
                    startWalkGuidance(nearest)
                }
            }
        }

        binding.houseMapView.onPointSelected = { _, _, suggestedRoom ->
            binding.etSpotName.setText(suggestedRoom)
            binding.tvMapHint.text = "📍 Tanlangan nuqta: $suggestedRoom — endi 'Shu joyni skanerlash' tugmasini bosing!"
        }

        // Quick preset room chips
        val chipIds = listOf(
            R.id.chipWindow, R.id.chipBalcony, R.id.chipLiving,
            R.id.chipBedroom, R.id.chipKitchen, R.id.chipDesk
        )
        chipIds.forEach { id ->
            findViewById<Chip>(id).setOnClickListener { view ->
                val chip = view as Chip
                val label = chip.text.toString()
                binding.etSpotName.setText(label)
                binding.houseMapView.selectPresetByName(label)
            }
        }

        binding.btnQuickScan.setOnClickListener {
            if (!isScanningSpot) {
                startQuickSpotScan()
            }
        }
    }

    private fun requestRequiredPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun updatePermissionBanner() {
        binding.layoutPermission.visibility =
            if (signalMonitor.hasPermissions()) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        compassTracker.start()
        if (isWalkScanning || guidingWalkTarget != null) {
            walkTracker.start()
        }
        startSignalPolling()
        if (soundRadarEnabled) startSoundRadar()
    }

    override fun onPause() {
        super.onPause()
        compassTracker.stop()
        walkTracker.stop()
        monitorJob?.cancel()
        stopSoundRadar()
    }

    override fun onDestroy() {
        super.onDestroy()
        toneGenerator?.release()
        toneGenerator = null
    }

    private fun startSignalPolling() {
        monitorJob?.cancel()
        monitorJob = lifecycleScope.launch {
            while (isActive) {
                val reading = signalMonitor.readSignal(selectedMode)
                latestReading = reading
                renderLiveReading(reading)
                delay(600L)
            }
        }
    }

    private fun renderLiveReading(reading: SignalReading) {
        binding.tvNetworkBadge.text = "${reading.networkLabel} • ${reading.operatorOrSsid}"
        binding.tvSignalDetail.text = reading.detailText
        binding.tvGradeBadge.text = SignalUtils.scoreToGradeUz(reading.score)
        binding.tvGradeBadge.setTextColor(SignalUtils.scoreToColorHex(reading.score))

        val zoneEmoji = when {
            reading.score >= 65 -> "🟢"
            reading.score >= 45 -> "🟡"
            else -> "🔴"
        }
        binding.tvWalkLiveBadge.text = "$zoneEmoji ${reading.dbm} dBm (${reading.score})"
        binding.tvWalkLiveBadge.setTextColor(SignalUtils.scoreToColorHex(reading.score))

        binding.radarView.updateLive(
            azimuth = currentAzimuth,
            score = reading.score,
            dbm = reading.dbm,
            recordSector = reading.isAvailable
        )
        updateCompassTexts()
        updateGuidanceStatus()
    }

    private fun updateCompassTexts() {
        val dirUz = SignalUtils.azimuthToDirectionUz(currentAzimuth)
        val scannedCount = binding.radarView.getScannedSectorCount()
        if (compassTracker.isSupported) {
            binding.tvCompassInfo.text =
                "🧭 ${currentAzimuth}° $dirUz  •  Skanerlangan: $scannedCount/16"
        } else {
            binding.tvCompassInfo.text = "Kompas sensori topilmadi (faqat signal o'lchanadi)"
        }

        val best = binding.radarView.getBestScannedSector()
        if (best != null) {
            val bestDir = SignalUtils.azimuthToDirectionUz(best.first)
            binding.tvBestDirectionLive.text =
                "Eng kuchli yo'nalish: 🧭 ${best.first}° $bestDir (${best.second} dBm)"
        }
    }

    private fun startQuickSpotScan() {
        val rawName = binding.etSpotName.text?.toString()?.trim().orEmpty()
        val spotName = if (rawName.isNotEmpty()) rawName else "Joy #${spots.size + 1}"

        isScanningSpot = true
        binding.btnQuickScan.isEnabled = false
        binding.progressScan.visibility = View.VISIBLE
        binding.tvScanStatus.visibility = View.VISIBLE
        binding.tvScanStatus.text = "1/2: Signal va yo'nalish o'lchanmoqda (3 soniya)..."

        lifecycleScope.launch {
            val dbmSamples = mutableListOf<Int>()
            val scoreSamples = mutableListOf<Int>()
            var peakDbm = -140
            var peakAzimuth = currentAzimuth
            var modeLabel = latestReading?.networkLabel ?: "Tarmoq"

            // Sample signal 8 times (~2.4 seconds)
            repeat(8) {
                val r = signalMonitor.readSignal(selectedMode)
                latestReading = r
                if (r.isAvailable) {
                    dbmSamples.add(r.dbm)
                    scoreSamples.add(r.score)
                    modeLabel = r.networkLabel
                    if (r.dbm > peakDbm) {
                        peakDbm = r.dbm
                        peakAzimuth = currentAzimuth
                    }
                }
                delay(300L)
            }

            // Use best radar sector if user already rotated 360 degrees
            binding.radarView.getBestScannedSector()?.let { (radarAngle, radarDbm) ->
                if (radarDbm > peakDbm) {
                    peakDbm = radarDbm
                    peakAzimuth = radarAngle
                }
            }

            binding.tvScanStatus.text = "2/2: Internet tezligi va Ping tekshirilmoqda..."
            val speed = SpeedProbe.runQuickTest()

            val avgDbm = if (dbmSamples.isNotEmpty()) dbmSamples.average().roundToInt() else -120
            val avgSigScore = if (scoreSamples.isNotEmpty()) scoreSamples.average().roundToInt() else 0
            val finalScore = SignalUtils.computeCombinedScore(
                signalScore = avgSigScore,
                pingMs = speed.pingMs,
                downloadMbps = speed.downloadMbps,
                speedOk = speed.success
            )

            val (mapX, mapY) = binding.houseMapView.getSelectedCoords(spotName)

            val newSpot = RoomSpot(
                id = UUID.randomUUID().toString(),
                name = spotName,
                modeLabel = modeLabel,
                avgDbm = avgDbm,
                bestDbm = if (peakDbm > -139) peakDbm else avgDbm,
                bestAzimuth = peakAzimuth,
                pingMs = speed.pingMs,
                downloadMbps = speed.downloadMbps,
                score = finalScore,
                timestamp = System.currentTimeMillis(),
                mapX = mapX,
                mapY = mapY
            )

            // Replace if same name exists, else add
            spots.removeAll { it.name.equals(spotName, ignoreCase = true) }
            spots.add(newSpot)
            spots.sortByDescending { it.score }
            spotRepository.saveAll(spots)

            isScanningSpot = false
            binding.btnQuickScan.isEnabled = true
            binding.progressScan.visibility = View.GONE
            binding.tvScanStatus.visibility = View.GONE
            binding.etSpotName.setText("")

            refreshSpotsUi()
            vibrateOnce(70L)

            Toast.makeText(
                this@MainActivity,
                "$spotName saqlandi! Ball: $finalScore (${SignalUtils.scoreToGradeUz(finalScore)})",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun loadSpots() {
        spots = spotRepository.loadAll()
        refreshSpotsUi()
    }

    private fun refreshSpotsUi() {
        binding.tvSpotCount.text = "${spots.size} ta joy"
        binding.tvEmptySpots.visibility = if (spots.isEmpty()) View.VISIBLE else View.GONE
        spotAdapter.submitList(spots, guidingSpot?.id)
        binding.houseMapView.setSpots(spots, guidingSpot?.id)

        val best = spots.firstOrNull()
        if (best != null) {
            val dirUz = SignalUtils.azimuthToDirectionUz(best.bestAzimuth)
            val speedText = if (best.downloadMbps > 0.0) "${best.downloadMbps} Mbps" else "Noma'lum"
            val pingText = if (best.pingMs > 0) "${best.pingMs} ms" else "--"

            binding.cardWinner.visibility = View.VISIBLE
            binding.tvWinnerSummary.text =
                "Telefoningizni \"${best.name}\" joyiga qo'ying va 🧭 $dirUz (${best.bestAzimuth}°) tomonga qarating.\n" +
                "⚡ Tezlik: $speedText  •  Ping: $pingText  •  Signal: ${best.bestDbm} dBm (${SignalUtils.scoreToGradeUz(best.score)})"
        } else {
            binding.cardWinner.visibility = View.GONE
        }
    }

    private fun startWalkScan() {
        isWalkScanning = true
        guidingWalkTarget = null
        binding.walkHeatmapView.setTarget(null)
        walkTracker.start()
        binding.btnWalkScanToggle.text = "⏹ Skanerlashni to'xtatish"
        binding.btnWalkScanToggle.backgroundTintList =
            android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#EF4444"))
        binding.tvWalkHint.text = "🚶 Uyingiz bo'ylab sekin yuring! (Xaritaga bosib ham nuqta qo'yishingiz mumkin)"
        // Record initial starting spot immediately
        recordWalkSample(walkTracker.posX, walkTracker.posY)
    }

    private fun stopWalkScan() {
        isWalkScanning = false
        if (guidingWalkTarget == null) {
            walkTracker.stop()
        }
        binding.btnWalkScanToggle.text = "▶ Skanerlashni boshlash"
        binding.btnWalkScanToggle.backgroundTintList =
            android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#10B981"))
        val best = binding.walkHeatmapView.getBestSample()
        if (best != null) {
            val dirUz = SignalUtils.azimuthToDirectionUz(best.azimuth)
            binding.tvWalkHint.text = "✅ Skanerlash tugadi! Eng zo'r yashil joy: ${best.dbm} dBm ($dirUz ${best.azimuth}°)."
            binding.btnNavigateBestGreen.visibility = View.VISIBLE
        }
    }

    private fun recordWalkSample(x: Float, y: Float) {
        val r = latestReading ?: signalMonitor.readSignal(selectedMode)
        if (!r.isAvailable) return
        val sample = HeatmapSample(
            x = x,
            y = y,
            dbm = r.dbm,
            score = r.score,
            azimuth = currentAzimuth
        )
        binding.walkHeatmapView.addSample(sample)
        val (gPct, _, rPct) = binding.walkHeatmapView.getZonePercentages()
        binding.tvWalkStats.text =
            "🟢 Yashil (zo'r): $gPct%   •   🔴 Qizil (rasvo): $rPct%   •   👣 ${walkTracker.stepCount} qadam"
        if (binding.walkHeatmapView.getBestSample() != null) {
            binding.btnNavigateBestGreen.visibility = View.VISIBLE
        }
    }

    private fun startWalkGuidance(target: HeatmapSample) {
        stopWalkScan()
        guidingSpot = null
        guidingWalkTarget = target
        walkTracker.start()
        binding.walkHeatmapView.setTarget(target)
        binding.radarView.setTargetDirection(target.azimuth)
        binding.layoutGuidance.visibility = View.VISIBLE
        binding.tvGuidanceTitle.text = "🏆 Eng zo'r yashil joyga yo'naltirish (${target.dbm} dBm)"
        updateGuidanceStatus()
    }

    private fun startGuidance(spot: RoomSpot) {
        guidingWalkTarget = null
        binding.walkHeatmapView.setTarget(null)
        guidingSpot = spot
        binding.radarView.setTargetDirection(spot.bestAzimuth)
        binding.layoutGuidance.visibility = View.VISIBLE
        binding.tvGuidanceTitle.text = "🎯 Maqsad: ${spot.name}"
        updateGuidanceStatus()
        spotAdapter.submitList(spots, guidingSpot?.id)
        binding.houseMapView.setSpots(spots, guidingSpot?.id)
    }

    private fun stopGuidance() {
        guidingSpot = null
        guidingWalkTarget = null
        if (!isWalkScanning) walkTracker.stop()
        binding.walkHeatmapView.setTarget(null)
        binding.radarView.setTargetDirection(null)
        binding.layoutGuidance.visibility = View.GONE
        spotAdapter.submitList(spots, null)
        binding.houseMapView.setSpots(spots, null)
    }

    private fun updateGuidanceStatus() {
        val walkTarget = guidingWalkTarget
        if (walkTarget != null) {
            val dx = walkTarget.x - walkTracker.posX
            val dy = walkTarget.y - walkTracker.posY
            val distM = hypot(dx.toDouble(), dy.toDouble())
            val stepsAway = (distM / 0.65).roundToInt()
            val liveDbm = latestReading?.dbm ?: -120
            val targetDirUz = SignalUtils.azimuthToDirectionUz(walkTarget.azimuth)

            if (distM <= 1.0) {
                val angleDiff = SignalUtils.angleDifference(currentAzimuth, walkTarget.azimuth)
                if (angleDiff <= 18) {
                    binding.tvGuidanceStatus.text =
                        "🔥 YETIB KELDINGIZ! SHU YERGA QO'YING!\n" +
                        "Yo'nalish to'g'ri: $targetDirUz (${walkTarget.azimuth}°) • Hozirgi signal: $liveDbm dBm"
                    val now = System.currentTimeMillis()
                    if (now - lastLockVibrateMs > 2500L) {
                        lastLockVibrateMs = now
                        vibrateOnce(80L)
                    }
                } else {
                    binding.tvGuidanceStatus.text =
                        "📍 Yashil nuqtadasiz! Endi telefonni $targetDirUz (${walkTarget.azimuth}°) tomonga burib qo'ying.\n" +
                        "Hozirgi signal: $liveDbm dBm  •  Maqsad: ${walkTarget.dbm} dBm"
                }
            } else {
                // Bearing to target: North (0°) is -Y, East (90°) is +X
                val bearingDeg = ((Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).roundToInt()) + 360) % 360
                val delta = ((bearingDeg - currentAzimuth + 540) % 360) - 180
                val dirInstruction = when {
                    kotlin.math.abs(delta) <= 22 -> "⬆️ To'g'riga yuring (~$stepsAway qadam)"
                    delta > 0 -> "➡️ O'ngga ${delta}° burilib ~$stepsAway qadam yuring"
                    else -> "⬅️ Chapga ${-delta}° burilib ~$stepsAway qadam yuring"
                }
                binding.tvGuidanceStatus.text =
                    "$dirInstruction\n" +
                    "Hozirgi signal: $liveDbm dBm  •  Yashil joy: ${walkTarget.dbm} dBm"
            }
            return
        }

        val target = guidingSpot ?: return
        val diff = SignalUtils.angleDifference(currentAzimuth, target.bestAzimuth)
        val targetDir = SignalUtils.azimuthToDirectionUz(target.bestAzimuth)
        val liveDbm = latestReading?.dbm ?: -120

        if (diff <= 14) {
            binding.tvGuidanceStatus.text =
                "✅ TO'G'RI YO'NALISH! ($targetDir ${target.bestAzimuth}°)\n" +
                "Shu holatda qo'ying! Hozirgi signal: $liveDbm dBm (Maqsad: ${target.bestDbm} dBm)"
            val now = System.currentTimeMillis()
            if (now - lastLockVibrateMs > 2500L) {
                lastLockVibrateMs = now
                vibrateOnce(45L)
            }
        } else {
            val delta = ((target.bestAzimuth - currentAzimuth + 540) % 360) - 180
            val turnHint = if (delta > 0) "➡️ O'ngga ${diff}° buring" else "⬅️ Chapga ${diff}° buring"
            binding.tvGuidanceStatus.text =
                "$turnHint (Sariq ko'rsatkichga qarab: $targetDir ${target.bestAzimuth}°)\n" +
                "Hozirgi signal: $liveDbm dBm  •  Maqsad: ${target.bestDbm} dBm"
        }
    }

    private fun startSoundRadar() {
        stopSoundRadar()
        if (toneGenerator == null) {
            toneGenerator = try {
                ToneGenerator(AudioManager.STREAM_MUSIC, 65)
            } catch (_: Exception) {
                null
            }
        }
        soundJob = lifecycleScope.launch {
            while (isActive && soundRadarEnabled) {
                val score = latestReading?.score ?: 0
                if (score > 10) {
                    val tone = when {
                        score >= 80 -> ToneGenerator.TONE_PROP_ACK
                        score >= 55 -> ToneGenerator.TONE_PROP_BEEP
                        else -> ToneGenerator.TONE_PROP_NACK
                    }
                    toneGenerator?.startTone(tone, 65)
                    val intervalMs = (1150L - (score * 9L)).coerceIn(220L, 1100L)
                    delay(intervalMs)
                } else {
                    delay(900L)
                }
            }
        }
    }

    private fun stopSoundRadar() {
        soundJob?.cancel()
        soundJob = null
    }

    @Suppress("DEPRECATION")
    private fun vibrateOnce(durationMs: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(
                        VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    v.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {
        }
    }
}
