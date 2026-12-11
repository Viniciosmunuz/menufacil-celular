package br.com.menufacildelivery.celular

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * A conversa com o MenuFácil.
 *
 * São as mesmas rotas que o Menu Fácil PC usa, sem uma linha nova do lado
 * do servidor: entra com o e-mail e a senha do painel, recebe um token do
 * aparelho, e daí em diante pergunta a fila e avisa o que saiu no papel.
 * A trava de não imprimir duas vezes é do servidor, não daqui -- é o que
 * deixa o celular e o computador ligados ao mesmo tempo sem papel dobrado.
 */
object Servidor {

    const val ENDERECO = "https://menufacildelivery.com.br"

    /** o que o login devolve quando o dono tem mais de um restaurante */
    class EscolhaDeRestaurante(val opcoes: List<Pair<String, String>>) : Exception("escolha o restaurante")

    class ErroDoServidor(val codigo: Int, val recado: String) : Exception(recado)

    /**
     * Entra com e-mail e senha e devolve o token deste aparelho.
     *
     * A senha não fica guardada em lugar nenhum: vale só para esta chamada.
     */
    class Entrada(val token: String, val restaurante: String)

    fun entrar(email: String, senha: String, nome: String, restauranteId: String?): Entrada {
        val corpo = JSONObject()
            .put("email", email)
            .put("senha", senha)
            .put("nome", nome)
        if (restauranteId != null) corpo.put("restaurante_id", restauranteId)

        val resposta = fala("POST", "/api/impressao/login", null, corpo)

        // mais de um restaurante: o servidor responde 300 com a lista em vez
        // do token, e o aplicativo pergunta qual antes de chamar de novo
        val escolha = resposta.optJSONArray("escolha_restaurante")
        if (escolha != null) {
            val opcoes = ArrayList<Pair<String, String>>(escolha.length())
            for (i in 0 until escolha.length()) {
                val r = escolha.getJSONObject(i)
                opcoes.add(r.getString("id") to r.getString("nome"))
            }
            throw EscolhaDeRestaurante(opcoes)
        }

        return Entrada(
            token = resposta.getString("token"),
            restaurante = resposta.optJSONObject("restaurante")?.optString("nome").orEmpty(),
        )
    }

    /** um pedido que ainda não saiu no papel, com a via já montada */
    class PedidoDaFila(val id: String, val numero: Int, val tentativa: Int, val linhas: List<String>)

    class Fila(val pareado: Boolean, val papelMm: Int, val pedidos: List<PedidoDaFila>)

    /**
     * O que falta imprimir.
     *
     * Pede com `vias=1`: a via de cada pedido vem junto, numa ida só. Numa
     * rede de restaurante, cada ida a mais é meio segundo a mais entre o
     * cliente apertar "pedir" e o papel sair.
     */
    fun fila(token: String, impressora: String?): Fila {
        val caminho = StringBuilder("/api/impressao/pedidos?vias=1")
        if (impressora != null) caminho.append("&impressora=").append(codificar(impressora))

        val resposta = fala("GET", caminho.toString(), token, null)
        val pedidos = ArrayList<PedidoDaFila>()
        val lista = resposta.optJSONArray("pedidos") ?: JSONArray()
        for (i in 0 until lista.length()) {
            val p = lista.getJSONObject(i)
            val via = p.optJSONObject("via") ?: continue
            pedidos.add(
                PedidoDaFila(
                    id = p.getString("id"),
                    numero = p.optInt("numero", 0),
                    tentativa = p.optInt("tentativa", 0),
                    linhas = linhasDe(via),
                )
            )
        }
        return Fila(
            pareado = resposta.optBoolean("pareado", false),
            papelMm = resposta.optInt("papel_mm", 80),
            pedidos = pedidos,
        )
    }

    /** avisa que a via saiu; daqui em diante o pedido não volta para a fila */
    fun marcarImpresso(token: String, pedidoId: String) {
        fala("POST", "/api/impressao/pedidos/$pedidoId/impresso", token, JSONObject())
    }

    /**
     * A via em linhas de texto, do jeito que o servidor já monta para o
     * Menu Fácil PC. O servidor manda também os dados separados, para quem
     * quiser desenhar o papel por conta própria; aqui não: o papel já sai
     * certo no computador, e duas montagens do mesmo papel viram dois
     * papéis diferentes com o tempo.
     */
    private fun linhasDe(via: JSONObject): List<String> {
        val linhas = via.optJSONArray("linhas")
        if (linhas != null) {
            val saida = ArrayList<String>(linhas.length())
            for (i in 0 until linhas.length()) saida.add(linhas.optString(i, ""))
            return saida
        }
        return via.optString("texto", "").split("\n")
    }

    private fun codificar(valor: String) = java.net.URLEncoder.encode(valor, "UTF-8")

    private fun fala(metodo: String, caminho: String, token: String?, corpo: JSONObject?): JSONObject {
        val conexao = URL(ENDERECO + caminho).openConnection() as HttpURLConnection
        try {
            conexao.requestMethod = metodo
            // o 300 do login tem de chegar aqui, e não ser seguido sozinho
            conexao.instanceFollowRedirects = false
            conexao.connectTimeout = 15_000
            conexao.readTimeout = 20_000
            conexao.setRequestProperty("Accept", "application/json")
            if (token != null) conexao.setRequestProperty("Authorization", "Bearer $token")
            if (corpo != null) {
                conexao.doOutput = true
                conexao.setRequestProperty("Content-Type", "application/json")
                conexao.outputStream.use { it.write(corpo.toString().toByteArray(Charsets.UTF_8)) }
            }

            val codigo = conexao.responseCode
            val fluxo = if (codigo in 200..299) conexao.inputStream else conexao.errorStream
            val texto = fluxo?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            val json = if (texto.isBlank()) JSONObject() else runCatching { JSONObject(texto) }.getOrElse { JSONObject() }

            // 300 não é erro aqui: é o servidor dizendo "este dono tem mais
            // de um restaurante, pergunte qual". O corpo vem junto.
            if (codigo == 300 && json.has("escolha_restaurante")) return json

            if (codigo !in 200..299) {
                throw ErroDoServidor(codigo, json.optString("erro").ifBlank { "Erro $codigo no servidor." })
            }
            return json
        } finally {
            conexao.disconnect()
        }
    }
}
