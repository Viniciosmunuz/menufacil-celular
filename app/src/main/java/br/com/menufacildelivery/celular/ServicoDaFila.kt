package br.com.menufacildelivery.celular

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * O serviço que fica de pé ouvindo a fila.
 *
 * É o coração do aplicativo: enquanto ele roda, o celular pergunta ao
 * MenuFácil de poucos em poucos segundos se entrou pedido, toca o aviso e
 * manda a via para a impressora sozinho -- ninguém aperta nada.
 *
 * Ele é um serviço em primeiro plano, com notificação fixa, porque é a
 * única forma de o Android não matar o aplicativo com a tela apagada. A
 * notificação que incomoda é o preço de o pedido sair às onze da noite com
 * o celular no bolso do dono.
 */
class ServicoDaFila : Service() {

    companion object {
        const val CANAL = "fila"
        const val AVISO_ID = 1

        fun ligar(contexto: Context) {
            val intencao = Intent(contexto, ServicoDaFila::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) contexto.startForegroundService(intencao)
            else contexto.startService(intencao)
        }

        fun desligar(contexto: Context) {
            contexto.stopService(Intent(contexto, ServicoDaFila::class.java))
        }

        /** a tela ouve isto para mostrar o que está acontecendo */
        const val NOVIDADE = "br.com.menufacildelivery.celular.NOVIDADE"
    }

    private val escopo = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var memoria: Memoria
    private var acordado: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        memoria = Memoria(this)
        criarCanal()
        // do Android 10 em diante o serviço precisa dizer para que serve;
        // sem o tipo, o sistema derruba o aplicativo na hora de subir
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(AVISO_ID, aviso("Esperando pedido"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(AVISO_ID, aviso("Esperando pedido"))
        }

        // sem isto o Android desliga o rádio e a rede dorme junto; o pedido
        // chega e ninguém escuta
        val energia = getSystemService(Context.POWER_SERVICE) as PowerManager
        acordado = energia.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "menufacil:fila").also {
            it.setReferenceCounted(false)
            it.acquire()
        }

        escopo.launch { rodar() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        memoria.ligado = true
        // START_STICKY: morreu por falta de memória, o Android levanta de novo
        return START_STICKY
    }

    override fun onDestroy() {
        memoria.ligado = false
        runCatching { acordado?.release() }
        escopo.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    /**
     * O laço.
     *
     * Cinco segundos é o intervalo do Menu Fácil PC, e a conta é a mesma:
     * ida e volta de ~200 ms, e o dono não percebe a diferença entre sair
     * agora e sair daqui a cinco segundos. Menos do que isso é consumo de
     * bateria e de função na Vercel sem ninguém ganhar nada.
     */
    private suspend fun rodar() {
        var errosSeguidos = 0

        while (escopo.isActive) {
            val token = memoria.token
            if (token == null) {
                contar("Entre com a sua conta do painel")
                delay(10_000)
                continue
            }

            try {
                val fila = Servidor.fila(token, memoria.impressoraNome.ifBlank { null })
                errosSeguidos = 0
                // guardada para a página de teste sair na mesma largura
                memoria.papelMm = fila.papelMm

                if (fila.pedidos.isEmpty()) {
                    contar("Esperando pedido")
                } else {
                    for (pedido in fila.pedidos) {
                        imprimirUm(pedido, fila.papelMm, token)
                    }
                }
            } catch (erro: Servidor.ErroDoServidor) {
                if (erro.codigo == 401) {
                    // o token caiu: parar de bater na porta e pedir login
                    memoria.token = null
                    contar("A conta saiu. Entre de novo.")
                } else {
                    contar("Servidor: ${erro.recado}")
                }
            } catch (erro: Exception) {
                errosSeguidos++
                contar("Sem internet (tentativa $errosSeguidos)")
            }

            // sem rede, espaçar: nove tentativas por minuto numa rede caída
            // só gastam bateria
            delay(if (errosSeguidos > 3) 20_000 else 5_000)
        }
    }

    private suspend fun imprimirUm(pedido: Servidor.PedidoDaFila, papelMm: Int, token: String) {
        val mac = memoria.impressoraMac
        if (mac == null) {
            contar("Escolha a impressora no aplicativo")
            delay(10_000)
            return
        }

        contar("Imprimindo o pedido ${pedido.numero}")
        Aviso.tocar(this)

        try {
            Impressora.imprimir(this, mac, pedido.linhas, papelMm)
        } catch (erro: Exception) {
            // não marca como impresso: o pedido continua na fila e sai
            // quando a impressora voltar. É de propósito -- comanda perdida
            // é pedido que a cozinha nunca vê.
            contar("A impressora não respondeu. Vou tentar de novo.")
            delay(5_000)
            return
        }

        runCatching { Servidor.marcarImpresso(token, pedido.id) }
            .onFailure {
                // imprimiu mas não conseguiu avisar: o servidor vai mandar o
                // mesmo pedido de novo. Papel repetido é chato; comanda
                // perdida é pior, e esta é a escolha que o Menu Fácil PC faz.
                contar("Saiu o pedido ${pedido.numero}, avisando o servidor…")
            }

        contar("Saiu o pedido ${pedido.numero}")
    }

    private fun contar(recado: String) {
        if (memoria.recado == recado) return
        memoria.recado = recado
        val gerente = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        gerente.notify(AVISO_ID, aviso(recado))
        sendBroadcast(Intent(NOVIDADE).setPackage(packageName))
    }

    private fun criarCanal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val canal = NotificationChannel(CANAL, "Pedidos", NotificationManager.IMPORTANCE_LOW).apply {
            description = "A notificação fixa que mantém o aplicativo ouvindo os pedidos."
            setShowBadge(false)
        }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(canal)
    }

    private fun aviso(texto: String): Notification {
        val abrir = PendingIntent.getActivity(
            this,
            0,
            Intent(this, TelaDaImpressora::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val construtor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CANAL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return construtor
            .setContentTitle(memoria.restaurante.ifBlank { "MenuFácil" })
            .setContentText(texto)
            .setSmallIcon(R.drawable.ic_aviso)
            .setContentIntent(abrir)
            .setOngoing(true)
            .build()
    }
}
