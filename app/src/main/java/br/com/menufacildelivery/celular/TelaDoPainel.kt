package br.com.menufacildelivery.celular

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import br.com.menufacildelivery.celular.databinding.TelaDoPainelBinding
import org.json.JSONObject

/**
 * O aplicativo: o painel do MenuFácil, inteiro, numa WebView.
 *
 * Antes havia duas entradas e duas contas. Uma tela nativa trocava e-mail
 * e senha por um token de impressão; o site, que não conhece esse token,
 * pedia a sua própria entrada logo em seguida e preenchia sozinho. Duas
 * telas de login para a mesma conta, e a segunda piscava.
 *
 * Agora quem entra é o site, uma vez. O token de impressão sai dessa
 * mesma sessão, por `/api/impressao/do-celular`, sem ninguém digitar nada
 * de novo. O serviço de impressão não mudou: ele continua falando por
 * token, em segundo plano, sem depender desta tela estar aberta.
 *
 * A ponte `window.menuFacilApp` do Menu Fácil PC continua fora de
 * propósito -- no Windows a janela fica aberta o dia todo, no Android o
 * sistema congela a WebView com a tela apagada.
 */
class TelaDoPainel : AppCompatActivity() {

    private lateinit var tela: TelaDoPainelBinding
    private lateinit var memoria: Memoria

    /** o carregamento sai uma vez só; depois dele a WebView manda na tela */
    private var jaRevelou = false

    /** uma volta de cada vez: a página chama onPageFinished mais de uma vez */
    private var pedindoToken = false

    /**
     * O prazo do carregamento.
     *
     * Rede ruim nao da erro: ela simplesmente nao responde, e onReceivedError
     * nunca chega. Sem prazo o dono fica olhando o logo para sempre, sem
     * aviso e sem saida -- visto num emulador de rede lenta, onde a tela
     * passou de 28 segundos parada no logo.
     */
    private val relogio = Handler(Looper.getMainLooper())
    private val prazo = Runnable { if (!jaRevelou) semResposta() }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(estadoSalvo: Bundle?) {
        super.onCreate(estadoSalvo)
        tela = TelaDoPainelBinding.inflate(layoutInflater)
        setContentView(tela.root)
        memoria = Memoria(this)

        tela.botaoTentar.setOnClickListener { recomecar() }

        with(tela.painel.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            // o painel já é feito para celular: deixar o site mandar no
            // tamanho evita a página larga com letra miúda no aparelho
            // pequeno, e o conteúdo esticado no grande
            useWideViewPort = false
            loadWithOverviewMode = false
        }

        // a sessão tem de sobreviver a fechar o aplicativo, senão o dono
        // digitaria a senha toda manhã
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(tela.painel, true)

        // só a nossa página alcança esta ponte: tudo que não for do
        // MenuFácil sai para o navegador do celular, logo abaixo
        tela.painel.addJavascriptInterface(Ponte(), "MenuFacilCelular")

        tela.painel.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(visao: WebView?, pedido: WebResourceRequest?): Boolean {
                val url = pedido?.url ?: return false
                // o painel abre o WhatsApp do cliente e o mapa do endereço:
                // isso é assunto do celular, não desta janela
                if (ehNosso(url.host)) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
                return true
            }

            override fun onPageFinished(visao: WebView?, url: String?) {
                revelar()
                cuidarDaConta(url.orEmpty())
            }


            /**
             * O desenhista da pagina morreu.
             *
             * A WebView desenha numa fatia separada do aplicativo, e num
             * celular barato de balcao essa fatia e a primeira que o
             * Android sacrifica quando falta memoria. Sem este metodo o
             * padrao do sistema e levar o aplicativo inteiro junto -- e
             * com ele a impressao, sem erro nenhum no log.
             *
             * Devolvendo true, quem morre e so a pagina, e a tela se
             * refaz do zero com uma WebView nova.
             */
            override fun onRenderProcessGone(visao: WebView?, detalhe: RenderProcessGoneDetail?): Boolean {
                (tela.painel.parent as? ViewGroup)?.removeView(tela.painel)
                tela.painel.destroy()
                recreate()
                return true
            }
            override fun onReceivedError(visao: WebView?, pedido: WebResourceRequest?, erro: WebResourceError?) {
                // só a página principal conta; uma imagem que não veio não
                // é motivo para cobrir o painel com tela de erro
                if (pedido?.isForMainFrame == true) semInternet()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tela.painel.canGoBack()) tela.painel.goBack() else finish()
            }
        })

        if (estadoSalvo == null) abrirPainel()
    }

    override fun onDestroy() {
        super.onDestroy()
        relogio.removeCallbacks(prazo)
    }

    private fun abrirPainel() {
        relogio.removeCallbacks(prazo)
        relogio.postDelayed(prazo, ESPERA_MS)
        tela.painel.loadUrl("${Servidor.ENDERECO}/painel")
    }

    override fun onStop() {
        super.onStop()
        // o sistema pode matar o processo a qualquer hora, e o cookie
        // perdido custa um login
        CookieManager.getInstance().flush()
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        tela.painel.saveState(estado)
    }

    override fun onRestoreInstanceState(estado: Bundle) {
        super.onRestoreInstanceState(estado)
        tela.painel.restoreState(estado)
        jaRevelou = false
    }

    // ---------------------------------------------------------- a tela

    /**
     * Tira o carregamento da frente.
     *
     * Só depois que a página terminou: até aqui ninguém sabe se o cookie
     * ainda vale, e revelar antes é mostrar a tela de entrar para quem já
     * estava logado -- o piscar que havia antes.
     */
    private fun revelar() {
        if (jaRevelou) return
        jaRevelou = true
        relogio.removeCallbacks(prazo)
        tela.carregando.visibility = View.GONE
    }

    private fun semInternet() = parar("Não consegui falar com o MenuFácil. Veja a internet do celular.")

    private fun semResposta() = parar("O MenuFácil está demorando a responder. A internet do celular está boa?")

    private fun parar(recado: String) {
        relogio.removeCallbacks(prazo)
        jaRevelou = false
        tela.carregando.visibility = View.VISIBLE
        tela.girando.visibility = View.GONE
        tela.recado.visibility = View.VISIBLE
        tela.recado.text = recado
        tela.botaoTentar.visibility = View.VISIBLE
    }

    private fun recomecar() {
        tela.girando.visibility = View.VISIBLE
        tela.recado.visibility = View.GONE
        tela.botaoTentar.visibility = View.GONE
        abrirPainel()
    }

    // --------------------------------------------------------- a conta

    private fun ehNosso(host: String?) = host != null && host.endsWith("menufacildelivery.com.br")

    /** `/painel/<id>/...` -- o restaurante que o dono está vendo agora */
    private fun restauranteDe(url: String): String? =
        Regex("/painel/([^/?#]+)").find(url)?.groupValues?.get(1)?.takeIf { it != "entrar" }

    /**
     * O que a página aberta diz sobre a conta.
     *
     * Caiu em `/entrar`: a sessão acabou ou o dono saiu. O token de
     * impressão daquela conta não vale mais, e deixá-lo guardado faria o
     * serviço bater na porta do servidor para sempre com uma chave morta.
     *
     * Está no painel e não há token: é a primeira vez, ou ele acabou de
     * entrar. Pede o token com a sessão que a página já tem.
     */
    private fun cuidarDaConta(url: String) {
        if (!ehNosso(android.net.Uri.parse(url).host)) return

        if (url.contains("/entrar")) {
            if (memoria.token != null) {
                memoria.token = null
                ServicoDaFila.desligar(this)
            }
            return
        }

        val restaurante = restauranteDe(url) ?: return
        if (memoria.token == null) pedirToken(restaurante)
    }

    /**
     * Pede o token de impressão para o servidor, pela sessão do site.
     *
     * O pedido sai de dentro da própria página, e não daqui: assim ele
     * leva o cookie do dono sem o aplicativo precisar ler cookie nenhum.
     * A resposta volta pela ponte, porque evaluateJavascript não sabe
     * esperar promessa -- devolveria um objeto vazio.
     */
    private fun pedirToken(restauranteId: String) {
        if (pedindoToken) return
        pedindoToken = true

        val aparelho = JSONObject.quote(Build.MODEL ?: "Celular")
        val roteiro = """
            (function () {
              fetch('/api/impressao/do-celular', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'X-MenuFacil-App': 'celular' },
                body: JSON.stringify({ restaurante_id: ${JSONObject.quote(restauranteId)}, nome: $aparelho })
              })
                .then(function (r) { return r.json(); })
                .then(function (j) { MenuFacilCelular.token(JSON.stringify(j)); })
                .catch(function (e) { MenuFacilCelular.token(JSON.stringify({ erro: String(e) })); });
            })();
        """.trimIndent()
        tela.painel.evaluateJavascript(roteiro) { }
    }

    private fun guardarToken(json: String) {
        pedindoToken = false
        val resposta = runCatching { JSONObject(json) }.getOrNull() ?: return
        val token = resposta.optString("token").takeIf { it.isNotBlank() } ?: return

        memoria.token = token
        memoria.restaurante = resposta.optJSONObject("restaurante")?.optString("nome").orEmpty()

        // sem impressora escolhida o aplicativo não serve para nada, e
        // esta é a única tela que o painel do site não tem como mostrar
        if (memoria.impressoraMac == null) {
            TelaDaImpressora.abrir(this)
        } else {
            ServicoDaFila.ligar(this)
        }
    }

    /**
     * A ponte com a página. Dois métodos, e nenhum deles entrega nada:
     * os dois só recebem uma ordem.
     *
     * Só o MenuFácil alcança ela -- qualquer outro endereço sai para o
     * navegador do celular antes de carregar. Ainda assim a origem é
     * conferida aqui, porque uma ponte vale para a página inteira.
     */
    private inner class Ponte {
        @JavascriptInterface
        fun token(json: String) {
            runOnUiThread {
                if (ehNosso(android.net.Uri.parse(tela.painel.url.orEmpty()).host)) guardarToken(json)
            }
        }

        /**
         * O botão "Impressora deste celular", no cartão de Ajustes.
         *
         * Sem ele a tela da impressora era um beco: a da primeira vez não
         * volta, e o aviso na barra só aparece com a impressão parada. Para
         * trocar de impressora com tudo funcionando era preciso desinstalar
         * o aplicativo.
         */
        @JavascriptInterface
        fun ajustes() {
            runOnUiThread {
                if (ehNosso(android.net.Uri.parse(tela.painel.url.orEmpty()).host)) {
                    TelaDaImpressora.abrir(this@TelaDoPainel)
                }
            }
        }
    }

    companion object {
        /** quinze segundos: cabe uma rede ruim de celular, e nao cabe um logo eterno */
        private const val ESPERA_MS = 15_000L

        fun abrir(de: Context) {
            de.startActivity(Intent(de, TelaDoPainel::class.java))
        }
    }
}
