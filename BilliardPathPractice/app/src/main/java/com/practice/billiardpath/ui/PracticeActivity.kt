package com.practice.billiardpath.ui

import android.os.Bundle
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.button.MaterialButton
import com.practice.billiardpath.R
import com.practice.billiardpath.math.BankPathCalculator
import com.practice.billiardpath.vision.HsvPracticeBallDetector

class PracticeActivity : AppCompatActivity() {

    private lateinit var tableView: PracticeTableView
    private lateinit var tvBounceCount: TextView
    private lateinit var tvBallRadius: TextView
    private lateinit var tvAngleStats: TextView

    private val visionDetector = HsvPracticeBallDetector(sampleStep = 3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_practice)

        tableView = findViewById(R.id.practiceTableView)
        tvBounceCount = findViewById(R.id.tvBounceCount)
        tvBallRadius = findViewById(R.id.tvBallRadius)
        tvAngleStats = findViewById(R.id.tvAngleStats)

        val seekBounceCount = findViewById<SeekBar>(R.id.seekBounceCount)
        val seekBallRadius = findViewById<SeekBar>(R.id.seekBallRadius)
        val switchMirrorGuide = findViewById<SwitchCompat>(R.id.switchMirrorGuide)
        val switchStartFromTarget = findViewById<SwitchCompat>(R.id.switchStartFromTarget)
        val btnOpenSettings = findViewById<MaterialButton>(R.id.btnOpenSettings)
        val settingsModal = findViewById<android.view.View>(R.id.settingsModalBackdrop)

        btnOpenSettings.setOnClickListener {
            settingsModal.visibility = android.view.View.VISIBLE
        }
        findViewById<MaterialButton>(R.id.btnCloseSettings).setOnClickListener {
            settingsModal.visibility = android.view.View.GONE
        }
        settingsModal.setOnClickListener {
            settingsModal.visibility = android.view.View.GONE
        }

        findViewById<MaterialButton>(R.id.btnFullScreenBounds).setOnClickListener {
            tableView.setFullScreenBounds()
        }

        tableView.onPathUpdated = { result ->
            val first = result.segments.firstOrNull()
            val bounceCountActual = (result.segments.size - 1).coerceAtLeast(0)
            if (first != null) {
                tvAngleStats.text = String.format(
                    "首段入射角：%.1f° (%s)\n實際計算段數：%d 彈",
                    first.incidenceAngleDeg,
                    first.hitWall.name,
                    bounceCountActual
                )
            } else {
                tvAngleStats.text = "首段入射角：--"
            }
        }

        seekBounceCount.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val bounces = progress + BankPathCalculator.MIN_BOUNCES
                tvBounceCount.text = "彈庫段數：$bounces 段"
                tableView.maxBounces = bounces
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        seekBallRadius.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvBallRadius.text = "球體半徑補償：$progress px"
                tableView.ballRadius = progress.toFloat()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        switchMirrorGuide.setOnCheckedChangeListener { _, isChecked ->
            tableView.showMirrorGuide = isChecked
        }

        switchStartFromTarget.setOnCheckedChangeListener { _, isChecked ->
            tableView.startFromTarget = isChecked
        }

        findViewById<SwitchCompat>(R.id.switchTransparentBg).setOnCheckedChangeListener { _, isChecked ->
            tableView.nearTransparentBg = isChecked
        }

        findViewById<SwitchCompat>(R.id.switchShowPockets).setOnCheckedChangeListener { _, isChecked ->
            tableView.showPockets = isChecked
        }

        findViewById<SwitchCompat>(R.id.switchEditTableBounds).setOnCheckedChangeListener { _, isChecked ->
            tableView.editTableBounds = isChecked
        }

        findViewById<MaterialButton>(R.id.btnVisionSelfTest).setOnClickListener {
            val snapshot = tableView.renderCleanTableBitmap()
            val detected = visionDetector.analyze(
                snapshot,
                calibratedTableHint = tableView.getCurrentTableBounds()
            )
            snapshot.recycle()
            tableView.setVisionOverlay(detected)
            Toast.makeText(this, detected.diagnosticNote, Toast.LENGTH_LONG).show()
        }

        findViewById<MaterialButton>(R.id.btnResetBalls).setOnClickListener {
            tableView.resetBalls()
        }

        findViewById<MaterialButton>(R.id.btnBackMain).setOnClickListener {
            finish()
        }
    }
}

