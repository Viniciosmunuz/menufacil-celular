# Menu Fácil Celular

Aplicativo Android que imprime os pedidos do MenuFácil numa impressora
Bluetooth. É o Menu Fácil PC para quem não tem computador: o celular fica
no balcão, pareado com a térmica de 58 mm, e o pedido sai no papel sozinho
— sem ninguém apertar nada.

Projeto separado do MenuFácil, como o Print Fácil. **Nada daqui vai para a
Vercel**: o site não hospeda o aplicativo, e o APK fica no Releases deste
repositório.

## Como funciona

O servidor já estava pronto; o aplicativo não precisou de uma rota nova.

1. O dono entra com o **e-mail e a senha do painel** (`/api/impressao/login`)
   e o celular recebe um token. A senha não fica guardada.
2. Ele escolhe a impressora entre as que o celular já tem pareadas.
3. O **serviço em primeiro plano** pergunta a fila de 5 em 5 segundos
   (`/api/impressao/pedidos?vias=1`), toca o aviso, imprime e avisa o
   servidor (`.../impresso`).

A trava de não imprimir duas vezes é do servidor. É o que permite o celular
e o computador ligados no mesmo restaurante sem papel dobrado.

## Decisões que já estão tomadas

- **Só Android.** O iOS não abre Bluetooth clássico para aplicativo nenhum
  e mata o aplicativo em segundo plano: celular bloqueado não imprimiria.
  Quem tem iPhone usa o painel no navegador e imprime num Android qualquer.
- **APK na mão, antes da Play Store.** Conta pessoal criada depois de
  nov/2023 exige 12 testadores por 14 dias. Para os primeiros restaurantes,
  o APK instalado na mão faz o mesmo serviço e corrige bug na hora.
- **O aplicativo é a impressora, não o painel.** Quem mostra os pedidos é o
  site. Duas telas de pedidos para manter seria um segundo painel.
- **Um modelo de impressora.** "Funciona com qualquer impressora Bluetooth"
  vira suporte técnico vitalício: cada térmica chinesa dorme, reconecta e
  trata acento de um jeito.

## Compilar

Não é na máquina de ninguém: o GitHub Actions compila. Cada push na `main`
gera o APK como artefato, e cada tag `v*` publica no Releases.

Para compilar localmente (precisa de JDK 17 e do SDK do Android):

```
gradle assembleDebug
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`.

## O que falta antes de pôr num restaurante

- Testar numa impressora de verdade. Nada aqui foi executado ainda: não há
  Java nem SDK do Android na máquina em que o código foi escrito, e não há
  impressora para testar.
- Conferir o acento no papel (`Testar` na tela manda uma página com
  "ação, pão, açaí"). Se sair sujo, a tabela de caracteres da impressora não
  é a PC860 e o `Impressora.kt` precisa de outra.
- Medir o consumo de bateria com o serviço rodando uma noite inteira.
- Decidir se o celular do balcão fica na tomada (a resposta provavelmente
  é sim).
