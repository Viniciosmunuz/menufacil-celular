#!/usr/bin/env bash
# As telas do aplicativo, fotografadas num emulador.
#
# O que da para fotografar aqui: a abertura, a entrada (que e a pagina do
# proprio site) e a tela da impressora. O painel logado NAO da: seria
# preciso a conta do dono, e a senha dele nao entra neste repositorio.
#
# O registro.txt vai junto de proposito. O log do Actions so abre com
# conta no GitHub, entao sem ele nao da para saber por que uma foto saiu
# errada, nem se o aplicativo quebrou ao reabrir.
set -u

PACOTE=br.com.menufacildelivery.celular
mkdir -p prints
REGISTRO=prints/registro.txt
: > "$REGISTRO"

anotar() { echo "$@" | tee -a "$REGISTRO"; }

naFrente() {
  adb shell dumpsys activity activities | grep -m1 'topResumedActivity' | sed 's/.*u0 //;s/ .*//'
}

foto() {
  adb exec-out screencap -p > "prints/$1.png"
  anotar "  foto: prints/$1.png ($(stat -c%s "prints/$1.png") bytes) tela=$(naFrente)"
}

quebrou() {
  local achado
  achado=$(adb logcat -d -b crash 2>/dev/null | grep -A 12 "$PACOTE" | tail -40)
  if [ -n "$achado" ]; then
    anotar "  !! QUEBROU:"
    echo "$achado" | tee -a "$REGISTRO"
  fi
}

# o emulador apaga a tela sozinho, e a foto sai da area de trabalho em vez
# do aplicativo: foi o que aconteceu nas duas primeiras rodadas
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP

anotar "instalando do zero, como num celular novo"
adb uninstall "$PACOTE" >/dev/null 2>&1
adb install -r menu-facil-celular.apk 2>&1 | tee -a "$REGISTRO"
adb shell pm grant "$PACOTE" android.permission.POST_NOTIFICATIONS 2>&1 | tee -a "$REGISTRO"
adb logcat -c

anotar ""
anotar "1. abertura: o splash do sistema e a nossa tela de carregamento"
adb shell am start -n "$PACOTE/.TelaDoPainel" 2>&1 | tee -a "$REGISTRO"
sleep 1
foto 1-abrindo
sleep 2
foto 2-carregando

anotar ""
anotar "3. entrar: a pagina do site dentro do aplicativo"
sleep 25
foto 3-entrar
quebrou

anotar ""
anotar "4. a tela da impressora"
# nao e exportada: o adb e barrado de proposito, e o SecurityException
# abaixo e o esperado, nao defeito do aplicativo
adb shell am start -n "$PACOTE/.TelaDaImpressora" 2>&1 | tail -3 | tee -a "$REGISTRO"
sleep 3
foto 4-impressora

anotar ""
anotar "5. fechar e abrir de novo, ainda sem login"
adb shell am force-stop "$PACOTE"
sleep 2
adb logcat -c
adb shell am start -n "$PACOTE/.TelaDoPainel" 2>&1 | tee -a "$REGISTRO"
# quem esta na frente, de dois em dois segundos: se o aplicativo aparecer
# e sumir, da para ver a hora exata em vez de adivinhar
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
  sleep 2
  anotar "  $((i * 2))s: $(naFrente)"
done
foto 5-reabrindo
quebrou

anotar ""

anotar ""
anotar "6. o emoji2 saiu mesmo do APK?"
AAPT=$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | tail -1)
if [ -n "$AAPT" ]; then
  if "$AAPT" dump xmltree --file AndroidManifest.xml menu-facil-celular.apk 2>/dev/null | grep -qi "EmojiCompatInitializer"; then
    anotar "  NAO: o EmojiCompatInitializer continua declarado no manifesto"
  else
    anotar "  SIM: nao ha EmojiCompatInitializer no manifesto do APK"
  fi
  anotar "  providers declarados:"
  "$AAPT" dump xmltree --file AndroidManifest.xml menu-facil-celular.apk 2>/dev/null | grep -A2 -i "E: provider" | grep -i "name" | tee -a "$REGISTRO"
else
  anotar "  (aapt2 nao encontrado)"
fi

anotar ""
anotar "7. quem esta segurando o provedor de fontes do Google"
adb shell dumpsys activity providers 2>/dev/null | grep -B3 -A20 "fonts.provider.FontsProvider" | grep -iE "Client|Connections|package|authority|fonts" | head -20 | tee -a "$REGISTRO"

anotar "o que o aplicativo disse ao longo do caminho:"
adb logcat -d 2>/dev/null | grep -iE "menufacildelivery|AndroidRuntime|chromium" | grep -viE "AppsFilter|NetworkFactory|ConnectivityService" | tail -30 | tee -a "$REGISTRO"

anotar ""
anotar "pronto"
ls -la prints/ | tee -a "$REGISTRO"
