package br.com.menufacildelivery.celular

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.ArrayAdapter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import br.com.menufacildelivery.celular.databinding.TelaDaImpressoraBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A impressora deste celular.
 *
 * É a segunda tela, e existe por uma razão só: qual aparelho Bluetooth é a
 * impressora do balcão é coisa deste celular, não da conta, e o painel do
 * site não tem como saber.
 *
 * O login saiu daqui. Quem entra é o site, dentro de [TelaDoPainel], uma
 * vez -- havia duas telas de entrar para a mesma conta, e esta era a
 * primeira delas.
 */
class TelaDaImpressora : AppCompatActivity() {

    private lateinit var tela: TelaDaImpressoraBinding
    private lateinit var memoria: Memoria

    /** o serviço avisa que aconteceu alguma coisa, e a tela se redesenha */
    private val ouvinte = object : BroadcastReceiver() {
        override fun onReceive(contexto: Context?, intencao: Intent?) = desenhar()
    }

    private val pedirNotificacao = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pedirBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { liberou ->
        if (liberou) escolherImpressora() else aviso("Sem o Bluetooth o aplicativo não consegue imprimir.")
    }

    override fun onCreate(estadoSalvo: Bundle?) {
        super.onCreate(estadoSalvo)
        tela = TelaDaImpressoraBinding.inflate(layoutInflater)
        setContentView(tela.root)
        memoria = Memoria(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pedirNotificacao.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        tela.botaoSair.setOnClickListener { sair() }
        tela.botaoImpressora.setOnClickListener { escolherImpressora() }
        tela.botaoLigar.setOnClickListener { ligarOuDesligar() }
        tela.botaoTeste.setOnClickListener { imprimirTeste() }
        tela.botaoPainel.setOnClickListener { finish() }

        desenhar()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            ouvinte,
            IntentFilter(ServicoDaFila.NOVIDADE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        desenhar()
    }

    override fun onStop() {
        super.onStop()
        runCatching { unregisterReceiver(ouvinte) }
    }

    // ---------------------------------------------------------------- tela

    private fun desenhar() {
        tela.nomeRestaurante.text = memoria.restaurante.ifBlank { "Restaurante" }
        tela.nomeImpressora.text = memoria.impressoraNome.ifBlank { "Nenhuma impressora escolhida" }

        val ligado = memoria.ligado
        tela.botaoLigar.text = if (ligado) "Parar de imprimir" else "Começar a imprimir"
        tela.situacao.text = when {
            !ligado -> "Parado"
            else -> memoria.recado.ifBlank { "Esperando pedido" }
        }
    }

    private fun aviso(texto: String) {
        AlertDialog.Builder(this).setMessage(texto).setPositiveButton("Entendi", null).show()
    }

    // --------------------------------------------------------------- conta

    /**
     * Sair leva as duas coisas junto: o token de impressão e o cookie do
     * site. Levar só uma deixaria o aplicativo meio dentro e meio fora --
     * o painel abrindo logado e o serviço com uma chave morta, ou o
     * contrário.
     */
    private fun sair() {
        AlertDialog.Builder(this)
            .setMessage("Sair da conta neste celular? Os pedidos param de ser impressos aqui.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Sair") { _, _ ->
                ServicoDaFila.desligar(this)
                semLembrete(this)
                memoria.esquecer()
                CookieManager.getInstance().removeAllCookies { }
                CookieManager.getInstance().flush()
                finish()
            }
            .show()
    }

    // ---------------------------------------------------------- impressora

    @SuppressLint("MissingPermission")
    private fun escolherImpressora() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !Impressora.temPermissao(this)) {
            pedirBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }

        val aparelhos = runCatching { Impressora.pareadas(this) }.getOrElse { emptyList() }
        if (aparelhos.isEmpty()) {
            aviso(
                "Nenhum aparelho pareado.\n\n" +
                    "Ligue a impressora, vá em Configurações › Bluetooth do celular e pareie com ela. " +
                    "Depois volte aqui."
            )
            return
        }

        val nomes = aparelhos.map { "${it.name ?: "Sem nome"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Qual é a impressora?")
            .setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, nomes)) { _, qual ->
                memoria.impressoraMac = aparelhos[qual].address
                memoria.impressoraNome = aparelhos[qual].name ?: aparelhos[qual].address
                desenhar()
            }
            .show()
    }

    private fun imprimirTeste() {
        val mac = memoria.impressoraMac
        if (mac == null) {
            aviso("Escolha a impressora primeiro.")
            return
        }
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Impressora.imprimir(
                        this@TelaDaImpressora,
                        mac,
                        listOf(
                            "MENUFACIL",
                            "",
                            "Teste de impressao",
                            memoria.restaurante,
                            "Papel: " + memoria.papelMm + " mm",
                            "",
                            "Acentos: ação, pão, açaí, José",
                            "Se a linha acima saiu certa, a",
                            "impressora fala portugues.",
                        ),
                        memoria.papelMm,
                    )
                }
                aviso("Mandei a página de teste.")
            } catch (erro: Impressora.SemPermissao) {
                aviso("O aplicativo precisa da permissão de Bluetooth para imprimir.")
            } catch (erro: Exception) {
                aviso("Não consegui imprimir. A impressora está ligada e perto?")
            }
        }
    }

    private fun ligarOuDesligar() {
        if (memoria.ligado) {
            ServicoDaFila.desligar(this)
            lembrete(this)
        } else {
            if (memoria.impressoraMac == null) {
                aviso("Escolha a impressora primeiro.")
                return
            }
            ServicoDaFila.ligar(this)
            semLembrete(this)
        }
        desenhar()
    }

    companion object {
        private const val LEMBRETE_ID = 42

        fun abrir(de: Context) {
            de.startActivity(Intent(de, TelaDaImpressora::class.java))
        }

        /**
         * O aviso de que a impressão está parada.
         *
         * Não é enfeite: com a impressão desligada o serviço some, e com
         * ele some a notificação fixa -- que é por onde se chega nesta
         * tela. Sem este lembrete, quem desliga a impressão e volta para o
         * painel fica sem porta nenhuma para ligar de novo.
         */
        fun lembrete(de: Context) {
            val abrir = PendingIntent.getActivity(
                de,
                1,
                Intent(de, TelaDaImpressora::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val construtor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(de, ServicoDaFila.CANAL)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(de)
            }
            val aviso = construtor
                .setSmallIcon(R.drawable.ic_aviso)
                .setContentTitle("Impressão parada")
                .setContentText("Toque para ligar de novo.")
                .setContentIntent(abrir)
                .setOngoing(true)
                .build()
            (de.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(LEMBRETE_ID, aviso)
        }

        fun semLembrete(de: Context) {
            (de.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(LEMBRETE_ID)
        }
    }
}
