package br.com.menufacildelivery.celular

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Religa sozinho depois que o celular reinicia.
 *
 * O aparelho do balcão cai na queda de luz, ou alguém reinicia sem pensar,
 * e o aplicativo fechado não imprime nada -- sem ninguém perceber, porque
 * o pedido chega no painel do mesmo jeito. Se o dono tinha deixado ligado,
 * volta ligado.
 */
class AoLigarOCelular : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intencao: Intent) {
        if (intencao.action != Intent.ACTION_BOOT_COMPLETED) return
        val memoria = Memoria(contexto)
        if (memoria.ligado && memoria.token != null) ServicoDaFila.ligar(contexto)
    }
}
