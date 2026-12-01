package com.ifpr.androidapptemplatear.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.ifpr.androidapptemplatear.MainActivity

class GameOverActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val motivo = intent.getStringExtra("motivo")
            ?: "O demônio foi mais rápido que você!"
        val pontos = intent.getIntExtra("pontos", 0)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(18, 12, 16))
        }

        val cardBackground = GradientDrawable().apply {
            setColor(Color.rgb(32, 22, 28))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(2), Color.rgb(220, 53, 69))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = cardBackground
            setPadding(dp(28), dp(36), dp(28), dp(36))
            elevation = dp(12).toFloat()
        }

        preencherTela(card, motivo, pontos)

        root.addView(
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

        setContentView(root)
    }

    private fun preencherTela(painel: LinearLayout, motivo: String, pontos: Int) {
        val iconeMorte = TextView(this).apply {
            text = "💀"
            textSize = 48f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }

        val titulo = TextView(this).apply {
            text = "GAME OVER"
            textSize = 32f
            letterSpacing = 0.08f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(255, 75, 92))
            gravity = Gravity.CENTER
        }

        val textoMotivo = TextView(this).apply {
            text = motivo
            textSize = 15f
            setTextColor(Color.rgb(210, 210, 220))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
        }

        val scoreBadgeBackground = GradientDrawable().apply {
            setColor(Color.argb(120, 0, 0, 0))
            cornerRadius = dp(12).toFloat()
        }

        val scoreBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = scoreBadgeBackground
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }

        val scoreLabel = TextView(this).apply {
            text = "PONTUAÇÃO FINAL"
            textSize = 11f
            letterSpacing = 0.1f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(160, 165, 175))
            gravity = Gravity.CENTER
        }

        val scoreFinal = TextView(this).apply {
            text = "$pontos PONTOS"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(255, 215, 64))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }

        scoreBox.addView(scoreLabel)
        scoreBox.addView(scoreFinal)

        val btnBackground = GradientDrawable().apply {
            setColor(Color.rgb(220, 53, 69))
            cornerRadius = dp(50).toFloat()
        }

        val btnJogarNovamente = Button(this).apply {
            text = "Jogar novamente"
            textSize = 16f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            background = btnBackground
            setTextColor(Color.WHITE)
            setPadding(dp(40), dp(14), dp(40), dp(14))
            elevation = dp(6).toFloat()
            setOnClickListener {
                startActivity(
                    Intent(this@GameOverActivity, MainActivity::class.java)
                )
                finish()
            }
        }

        painel.addView(iconeMorte)
        painel.addView(titulo)
        painel.addView(textoMotivo)
        painel.addView(
            scoreBox,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(28)
            }
        )
        painel.addView(
            btnJogarNovamente,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}