package br.com.menufacildelivery.celular

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import br.com.menufacildelivery.celular.databinding.TelaPrincipalBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope

/**
 * Os ajustes do aparelho: a conta, a impressora e o botão de ligar.
 *
 * Era a única tela, quando o aplicativo só imprimia. Agora ele abre o
 * painel ([TelaDoPainel]) e esta fica atrás, para o que o painel do site
 * não tem como ajustar -- qual impressora Bluetooth é a do balcão.
 *
 * Tela de pedido continua não existindo aqui, de propósito: quem mostra
 * pedido é o painel, e um segundo painel feito em Kotlin envelheceria a
 * cada mudança no MenuFácil.
 */
class TelaPrincipal : AppCompatActivity() {

    private lateinit var tela: TelaPrincipalBinding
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
        tela = TelaPrincipalBinding.inflate(layoutInflater)
        setContentView(tela.root)
        memoria = Memoria(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pedirNotificacao.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        tela.botaoEntrar.setOnClickListener { entrar(null) }
        tela.botaoSair.setOnClickListener { sair() }
        tela.botaoImpressora.setOnClickListener { escolherImpressora() }
        tela.botaoLigar.setOnClickListener { ligarOuDesligar() }
        tela.botaoTeste.setOnClickListener { imprimirTeste() }
        tela.botaoPainel.setOnClickListener { TelaDoPainel.abrir(this) }

        desenhar()

        // quem já entrou cai direto no painel: o aplicativo é o painel, e
        // estes ajustes são a segunda tela. Só na abertura -- voltando do
        // painel, esta tela fica, senão não haveria como sair dela.
        if (estadoSalvo == null && memoria.token != null) TelaDoPainel.abrir(this)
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
        val entrou = memoria.token != null
        tela.blocoLogin.visibility = if (entrou) View.GONE else View.VISIBLE
        tela.blocoAparelho.visibility = if (entrou) View.VISIBLE else View.GONE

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

    private fun entrar(restauranteId: String?) {
        val email = tela.campoEmail.text.toString().trim()
        val senha = tela.campoSenha.text.toString()
        if (email.isEmpty() || senha.isEmpty()) {
            aviso("Informe o e-mail e a senha do painel.")
            return
        }

        tela.botaoEntrar.isEnabled = false
        tela.botaoEntrar.text = "Entrando…"

        lifecycleScope.launch {
            try {
                val entrada = withContext(Dispatchers.IO) {
                    Servidor.entrar(email, senha, android.os.Build.MODEL ?: "Celular", restauranteId)
                }
                memoria.token = entrada.token
                memoria.restaurante = entrada.restaurante
                tela.campoSenha.setText("")
                desenhar()
                // a senha vai junto só nesta passagem: o painel do site tem
                // a sua própria entrada, e sem isto o dono digitaria duas
                // vezes. Dali em diante o cookie resolve.
                TelaDoPainel.abrir(this@TelaPrincipal, email, senha)
            } catch (escolha: Servidor.EscolhaDeRestaurante) {
                perguntarRestaurante(escolha.opcoes)
            } catch (erro: Servidor.ErroDoServidor) {
                aviso(erro.recado)
            } catch (erro: Exception) {
                aviso("Não consegui falar com o MenuFácil. Veja a internet do celular.")
            } finally {
                tela.botaoEntrar.isEnabled = true
                tela.botaoEntrar.text = "Entrar"
            }
        }
    }

    private fun perguntarRestaurante(opcoes: List<Pair<String, String>>) {
        val nomes = opcoes.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Qual restaurante?")
            .setItems(nomes) { _, qual -> entrar(opcoes[qual].first) }
            .show()
    }

    private fun sair() {
        AlertDialog.Builder(this)
            .setMessage("Sair da conta neste celular? Os pedidos param de ser impressos aqui.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Sair") { _, _ ->
                ServicoDaFila.desligar(this)
                memoria.esquecer()
                desenhar()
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
                        this@TelaPrincipal,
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
            } catch (erro: Exception) {
                aviso("A impressora não respondeu. Veja se ela está ligada e pareada.")
            }
        }
    }

    // ---------------------------------------------------------- ligar

    private fun ligarOuDesligar() {
        if (memoria.ligado) {
            ServicoDaFila.desligar(this)
            memoria.ligado = false
            desenhar()
            return
        }

        if (memoria.impressoraMac == null) {
            aviso("Escolha a impressora antes de começar.")
            return
        }
        ServicoDaFila.ligar(this)
        memoria.ligado = true
        desenhar()
    }
}
