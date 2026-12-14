#!/usr/bin/env bash
# As telas do aplicativo, fotografadas num emulador.
#
# O que da para fotografar aqui: o carregamento, a entrada (que e a pagina
# do proprio site) e a tela da impressora. O painel logado NAO da -- seria
# preciso a conta do dono, e a senha dele nao entra em lugar nenhum deste
# repositorio. Esse print e dele.
set -eu

PACOTE=br.com.menufacildelivery.celular
mkdir -p prints

foto() {
  adb exec-out screencap -p > "prints/$1.png"
  echo "  -> prints/$1.png ($(stat -c%s "prints/$1.png") bytes)"
}

echo "instalando do zero (sem login, como num celular novo)"
adb uninstall "$PACOTE" >/dev/null 2>&1 || true
adb install -r menu-facil-celular.apk

# a permissao de notificacao e perguntada na abertura; concedida antes, a
# caixa de dialogo do sistema nao entra na frente das fotos
adb shell pm grant "$PACOTE" android.permission.POST_NOTIFICATIONS || true

echo "1. carregamento"
adb shell am start -n "$PACOTE/.TelaDoPainel" >/dev/null
sleep 2
foto 1-carregando

echo "2. entrar (a pagina do site dentro do aplicativo)"
# tempo de sobra: o emulador e lento e a pagina vem da internet
sleep 25
foto 2-entrar

echo "3. a tela da impressora"
adb shell am start -n "$PACOTE/.TelaDaImpressora" >/dev/null 2>&1 || echo "  (nao abriu: atividade nao exportada)"
sleep 4
foto 3-impressora

echo "4. a lista de impressoras pareadas"
# o emulador nao tem Bluetooth: o aplicativo deve dizer isso em vez de
# quebrar, e e justamente esse aviso que interessa ver
adb shell input tap 540 980 >/dev/null 2>&1 || true
sleep 3
foto 4-sem-bluetooth

echo "5. fechar e abrir de novo, ainda sem login"
adb shell am force-stop "$PACOTE"
sleep 2
adb shell am start -n "$PACOTE/.TelaDoPainel" >/dev/null
sleep 20
foto 5-reabrindo

echo "pronto"
ls -la prints/
