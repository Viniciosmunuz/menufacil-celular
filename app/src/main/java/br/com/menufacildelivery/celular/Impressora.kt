package br.com.menufacildelivery.celular

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.util.UUID

/**
 * A impressora Bluetooth.
 *
 * É o pedaço que a análise de dezembro apontava como o caro: cada térmica
 * chinesa de 58 mm dorme, reconecta e trata acento de um jeito. O que dá
 * para fazer daqui é não guardar conexão aberta -- abre, imprime, fecha --
 * e escrever o acento numa tabela que essas impressoras entendem.
 */
object Impressora {

    /** SPP: o perfil de porta serial, por onde a térmica fala */
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    class SemPermissao : Exception("Falta a permissão de Bluetooth.")
    class SemImpressora(val procurada: String) : Exception("Impressora não encontrada: $procurada")
    class NaoImprimiu(causa: Throwable) : Exception(causa.message, causa)

    fun temPermissao(contexto: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(contexto, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** as impressoras já pareadas no celular, para o dono escolher a dele */
    @SuppressLint("MissingPermission")
    fun pareadas(contexto: Context): List<BluetoothDevice> {
        if (!temPermissao(contexto)) throw SemPermissao()
        val adaptador = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
        if (!adaptador.isEnabled) return emptyList()
        return adaptador.bondedDevices?.toList().orEmpty()
    }

    /**
     * Manda a via para o papel.
     *
     * Abre a conexão, escreve e fecha. Guardar a conexão aberta entre um
     * pedido e outro parece mais rápido e é onde mora o bug clássico: a
     * impressora dorme, o socket continua "aberto" do lado do Android, e a
     * via some sem erro nenhum. Abrir de novo custa um segundo e sempre
     * falha barulhento quando falha.
     */
    @SuppressLint("MissingPermission")
    fun imprimir(contexto: Context, enderecoMac: String, linhas: List<String>, papelMm: Int) {
        if (!temPermissao(contexto)) throw SemPermissao()

        val adaptador = BluetoothAdapter.getDefaultAdapter() ?: throw SemImpressora(enderecoMac)
        val aparelho = adaptador.bondedDevices?.firstOrNull { it.address == enderecoMac }
            ?: throw SemImpressora(enderecoMac)

        var socket: BluetoothSocket? = null
        try {
            socket = aparelho.createRfcommSocketToServiceRecord(SPP)
            // a busca atrapalha a conexão e deixa o socket pendurado
            runCatching { adaptador.cancelDiscovery() }
            socket.connect()
            socket.outputStream.use { saida -> escrever(saida, linhas, papelMm) }
        } catch (erro: Exception) {
            throw NaoImprimiu(erro)
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun escrever(saida: OutputStream, linhas: List<String>, papelMm: Int) {
        val colunas = if (papelMm <= 58) 32 else 48

        saida.write(byteArrayOf(0x1B, 0x40))             // ESC @  zera a impressora
        saida.write(byteArrayOf(0x1B, 0x74, 0x03))       // ESC t 3  tabela PC860 (português)
        saida.write(byteArrayOf(0x1B, 0x61, 0x00))       // ESC a 0  alinha à esquerda

        for (linha in linhas) {
            // a via já vem quebrada na largura certa pelo servidor; o corte
            // aqui é só a rede de segurança para uma linha que passe
            val texto = if (linha.length > colunas) linha.substring(0, colunas) else linha
            saida.write(Cp860.bytes(texto))
            saida.write(byteArrayOf(0x0A))
        }

        saida.write(byteArrayOf(0x0A, 0x0A, 0x0A, 0x0A)) // espaço para a mão alcançar o papel
        saida.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // GS V B 0  corta, nas que cortam
        saida.flush()
        // a térmica engole o fim do papel se o socket fechar na mesma hora
        Thread.sleep(400)
    }
}

/**
 * Português na térmica.
 *
 * A impressora não fala UTF-8: ela tem uma tabela de 256 posições, e a que
 * essas de 58 mm trazem de fábrica para o Brasil é a PC860, de Portugal.
 * Mandar UTF-8 cru faz "ç" sair como dois caracteres sujos -- o defeito que
 * aparece no primeiro pedido com "Ação" ou "Refrigerante em lata gelado, açaí".
 *
 * O que não estiver na tabela sai sem acento, que é pior do que o acento
 * certo e muito melhor do que um símbolo que ninguém lê.
 */
private object Cp860 {

    private val TABELA: Map<Char, Int> = buildMap {
        put('Ç', 0x80); put('ü', 0x81); put('é', 0x82); put('â', 0x83)
        put('ã', 0x84); put('à', 0x85); put('Á', 0x86); put('ç', 0x87)
        put('ê', 0x88); put('Ê', 0x89); put('è', 0x8A); put('Í', 0x8B)
        put('Ô', 0x8C); put('ì', 0x8D); put('Ã', 0x8E); put('Â', 0x8F)
        put('É', 0x90); put('À', 0x91); put('È', 0x92); put('ô', 0x93)
        put('õ', 0x94); put('ò', 0x95); put('Ú', 0x96); put('ù', 0x97)
        put('Ì', 0x98); put('Õ', 0x99); put('Ü', 0x9A); put('¢', 0x9B)
        put('£', 0x9C); put('Ù', 0x9D); put('₧', 0x9E); put('Ó', 0x9F)
        put('á', 0xA0); put('í', 0xA1); put('ó', 0xA2); put('ú', 0xA3)
        put('ñ', 0xA4); put('Ñ', 0xA5); put('ª', 0xA6); put('º', 0xA7)
        put('¿', 0xA8); put('Ò', 0xA9)
    }

    /** o acento que a tabela não tem vira a letra sem acento */
    private val SEM_ACENTO: Map<Char, Char> = buildMap {
        put('ä', 'a'); put('ë', 'e'); put('ï', 'i'); put('ö', 'o')
        put('Ä', 'A'); put('Ë', 'E'); put('Ï', 'I'); put('Ö', 'O')
        put('î', 'i'); put('û', 'u'); put('Î', 'I'); put('Û', 'U')
    }

    fun bytes(texto: String): ByteArray {
        val saida = ByteArray(texto.length)
        for (i in texto.indices) {
            val c = texto[i]
            val codigo = when {
                c.code < 128 -> c.code
                TABELA.containsKey(c) -> TABELA.getValue(c)
                SEM_ACENTO.containsKey(c) -> SEM_ACENTO.getValue(c).code
                else -> '?'.code
            }
            saida[i] = codigo.toByte()
        }
        return saida
    }
}
