package br.com.menufacildelivery.celular

import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * O apito do pedido novo.
 *
 * Toca o som de notificação do próprio celular em volume de alarme, e não
 * um som embutido: o dono já reconhece o som do aparelho dele, e um arquivo
 * nosso significaria pedir a ele para achar onde se troca esse som.
 *
 * Vibra junto porque o balcão de hamburgueria às dez da noite tem música.
 */
object Aviso {

    fun tocar(contexto: Context) {
        runCatching {
            val som = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val toque = RingtoneManager.getRingtone(contexto, som)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                toque.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            toque.play()
        }

        runCatching {
            val motor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (contexto.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                contexto.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            // dois toques curtos: é o padrão que se lê como "chegou", e não
            // como "alguma coisa deu errado"
            val desenho = longArrayOf(0, 180, 120, 180)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                motor.vibrate(VibrationEffect.createWaveform(desenho, -1))
            } else {
                @Suppress("DEPRECATION")
                motor.vibrate(desenho, -1)
            }
        }
    }
}
