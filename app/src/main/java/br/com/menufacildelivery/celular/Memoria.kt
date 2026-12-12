package br.com.menufacildelivery.celular

import android.content.Context

/**
 * O que o aplicativo lembra entre uma abertura e outra: o token do
 * aparelho, a impressora escolhida e o nome do restaurante.
 *
 * A senha do dono não entra aqui -- ela vale só para a chamada de login.
 */
class Memoria(contexto: Context) {

    private val caixa = contexto.applicationContext
        .getSharedPreferences("menufacil", Context.MODE_PRIVATE)

    var token: String?
        get() = caixa.getString("token", null)
        set(valor) = caixa.edit().putString("token", valor).apply()

    var restaurante: String
        get() = caixa.getString("restaurante", "").orEmpty()
        set(valor) = caixa.edit().putString("restaurante", valor).apply()

    /** endereço da impressora (o MAC), que é o que não muda de nome */
    var impressoraMac: String?
        get() = caixa.getString("impressora_mac", null)
        set(valor) = caixa.edit().putString("impressora_mac", valor).apply()

    var impressoraNome: String
        get() = caixa.getString("impressora_nome", "").orEmpty()
        set(valor) = caixa.edit().putString("impressora_nome", valor).apply()

    /** o dono deixou o aplicativo ligado: volta assim depois de reiniciar */
    var ligado: Boolean
        get() = caixa.getBoolean("ligado", false)
        set(valor) = caixa.edit().putBoolean("ligado", valor).apply()

    /**
     * A largura da bobina, como o painel do restaurante diz: 80 ou 58.
     *
     * Quem manda é o servidor, que já entrega a via quebrada na medida
     * certa -- isto aqui é cópia, guardada só para a página de teste sair
     * na mesma largura dos pedidos. Sem ela o teste mentia: saía sempre em
     * 80, mesmo com o painel em 58.
     */
    var papelMm: Int
        get() = caixa.getInt("papel_mm", 80)
        set(valor) = caixa.edit().putInt("papel_mm", valor).apply()

    /** a última coisa que aconteceu, para a tela e a notificação contarem */
    var recado: String
        get() = caixa.getString("recado", "").orEmpty()
        set(valor) = caixa.edit().putString("recado", valor).apply()

    fun esquecer() {
        caixa.edit().clear().apply()
    }
}
