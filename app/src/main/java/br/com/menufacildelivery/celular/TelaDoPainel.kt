package br.com.menufacildelivery.celular

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import br.com.menufacildelivery.celular.databinding.TelaDoPainelBinding

/**
 * O painel, dentro do aplicativo.
 *
 * Mesmo esquema do Menu Fácil PC: a casca não desenha tela de pedido
 * nenhuma, ela abre o painel do site. Um segundo painel feito aqui
 * envelheceria sozinho a cada mudança no MenuFácil.
 *
 * O que NÃO é igual ao PC: lá o painel aberto é quem imprime, pela ponte
 * `window.menuFacilApp`. Aqui não -- quem imprime continua sendo o
 * ServicoDaFila, em segundo plano. No Windows a janela fica aberta o dia
 * todo; no Android o sistema congela a WebView com a tela apagada e mata o
 * processo quando quer, e aí o pedido não sairia justamente com o celular
 * no bolso, que é o estado normal de um balcão. Por isso a ponte não é
 * instalada: sem ela o painel se comporta como no navegador e não tenta
 * assumir a impressão.
 */
class TelaDoPainel : AppCompatActivity() {

    private lateinit var tela: TelaDoPainelBinding
    private lateinit var memoria: Memoria

    /** a senha só existe nesta volta, para entrar no site sem digitar de novo */
    private var emailParaEntrar: String? = null
    private var senhaParaEntrar: String? = null

    /** entrar sozinho acontece uma vez; errando a senha, quem resolve é o dono */
    private var jaTentouEntrar = false

    private val ouvinte = object : BroadcastReceiver() {
        override fun onReceive(contexto: Context?, intencao: Intent?) = desenharSituacao()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(estadoSalvo: Bundle?) {
        super.onCreate(estadoSalvo)
        tela = TelaDoPainelBinding.inflate(layoutInflater)
        setContentView(tela.root)
        memoria = Memoria(this)

        emailParaEntrar = intent.getStringExtra(EXTRA_EMAIL)
        senhaParaEntrar = intent.getStringExtra(EXTRA_SENHA)

        tela.botaoAjustes.setOnClickListener { finish() }

        with(tela.painel.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            // o painel é feito para celular; deixar o site mandar no zoom
            // evita a página larga com letra miúda
            useWideViewPort = false
            loadWithOverviewMode = false
        }

        // a sessão tem de sobreviver a fechar o aplicativo: sem isto o dono
        // digitaria a senha toda manhã
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(tela.painel, true)

        tela.painel.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(visao: WebView?, pedido: WebResourceRequest?): Boolean {
                val url = pedido?.url ?: return false
                // o painel abre o WhatsApp do cliente e o cardápio público;
                // isso é assunto do celular, não desta janela
                if (url.host?.endsWith("menufacildelivery.com.br") == true) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
                return true
            }

            override fun onPageFinished(visao: WebView?, url: String?) {
                if (url != null && url.contains("/entrar")) entrarSozinho()
                desenharSituacao()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tela.painel.canGoBack()) tela.painel.goBack() else finish()
            }
        })

        if (estadoSalvo == null) tela.painel.loadUrl("${Servidor.ENDERECO}/painel")
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            ouvinte,
            IntentFilter(ServicoDaFila.NOVIDADE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        desenharSituacao()
    }

    override fun onStop() {
        super.onStop()
        runCatching { unregisterReceiver(ouvinte) }
        // a sessão no disco, e não só na memória: o sistema pode matar o
        // processo a qualquer hora, e o cookie perdido custa um login
        CookieManager.getInstance().flush()
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        tela.painel.saveState(estado)
    }

    override fun onRestoreInstanceState(estado: Bundle) {
        super.onRestoreInstanceState(estado)
        tela.painel.restoreState(estado)
    }

    /**
     * A faixa de cima: a única coisa que o painel do site não tem como
     * dizer. Ele mostra o aparelho ligado porque o servidor o viu; quem
     * sabe se a impressora respondeu agora é só este aplicativo.
     */
    private fun desenharSituacao() {
        val ligado = memoria.ligado
        tela.situacao.text = if (ligado) memoria.recado.ifBlank { "Imprimindo" } else "Impressão parada"
        tela.situacao.setTextColor(
            ContextCompat.getColor(this, if (ligado) R.color.marca else R.color.apagado)
        )
    }

    /**
     * Preenche a entrada do site com o que o dono acabou de digitar.
     *
     * Os dois campos são `defaultValue` no React, não controlados: pôr o
     * valor direto e pedir o envio ao formulário funciona, e é o mesmo
     * caminho do dedo humano. A senha nunca é gravada -- veio na intenção,
     * vale para esta tentativa e some com a tela.
     */
    private fun entrarSozinho() {
        val email = emailParaEntrar ?: return
        val senha = senhaParaEntrar ?: return
        if (jaTentouEntrar) return
        jaTentouEntrar = true

        val roteiro = """
            (function () {
              var tentativas = 0;
              function entrar() {
                var u = document.querySelector('input[name="email"]');
                var s = document.querySelector('input[name="password"]');
                // a página pode não ter acabado de montar; o formulário
                // funciona antes do React pegar, mas ele precisa existir
                if (!u || !s) {
                  if (tentativas++ < 10) setTimeout(entrar, 300);
                  return;
                }
                u.value = ${aspas(email)};
                s.value = ${aspas(senha)};
                u.dispatchEvent(new Event('input', { bubbles: true }));
                s.dispatchEvent(new Event('input', { bubbles: true }));
                (u.form || document.querySelector('form')).requestSubmit();
              }
              entrar();
            })();
        """.trimIndent()
        tela.painel.evaluateJavascript(roteiro) { }

        senhaParaEntrar = null
    }

    companion object {
        private const val EXTRA_EMAIL = "email"
        private const val EXTRA_SENHA = "senha"

        /** o email e a senha só vêm logo depois do dono digitar; depois disso o cookie basta */
        fun abrir(de: Context, email: String? = null, senha: String? = null) {
            de.startActivity(
                Intent(de, TelaDoPainel::class.java)
                    .putExtra(EXTRA_EMAIL, email)
                    .putExtra(EXTRA_SENHA, senha)
            )
        }

        /** texto virando literal de JavaScript: o JSON cuida de aspa, barra e acento */
        private fun aspas(texto: String) = org.json.JSONObject.quote(texto)
    }
}
