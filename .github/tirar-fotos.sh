#!/usr/bin/env bash
# As telas do aplicativo, fotografadas num emulador.
#
# O painel logado NAO entra aqui: seria preciso a conta do dono, e a senha
# dele nao entra neste repositorio.
#
# O registro.txt vai junto de proposito. O log do Actions so abre com
# conta no GitHub, entao sem ele nao da para saber por que uma foto saiu
# errada, nem se o aplicativo quebrou.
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

# Como root o adb abre tela que nao e exportada. Serve so para a foto: a
# TelaDaImpressora continua fechada para outros aplicativos num celular de
# verdade, e era isso que o SecurityException das rodadas passadas provava.
adb root >/dev/null 2>&1 && adb wait-for-device

# o emulador apaga a tela sozinho, e a foto sai da area de trabalho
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
adb shell am start -n "$PACOTE/.TelaDaImpressora" 2>&1 | tail -3 | tee -a "$REGISTRO"
sleep 4
foto 4-impressora

anotar ""
anotar "5. fechar e abrir de novo, ainda sem login"
adb shell am force-stop "$PACOTE"
sleep 2
adb logcat -c
adb shell am start -n "$PACOTE/.TelaDoPainel" 2>&1 | tee -a "$REGISTRO"
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
  sleep 2
  anotar "  $((i * 2))s: $(naFrente)"
done
foto 5-reabrindo
quebrou

anotar ""
anotar "6. o emoji2 saiu mesmo do APK?"
AAPT=$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | tail -1)
if [ -n "$AAPT" ]; then
  if "$AAPT" dump xmltree --file AndroidManifest.xml menu-facil-celular.apk 2>/dev/null | grep -qi "EmojiCompatInitializer"; then
    anotar "  NAO: o EmojiCompatInitializer continua no manifesto"
  else
    anotar "  SIM: nao ha EmojiCompatInitializer no manifesto do APK"
  fi
fi

anotar ""
anotar ""
anotar "7. quem do NOSSO processo esta ligado em provedor de fora"
adb shell dumpsys activity providers 2>/dev/null | grep -iE "$PACOTE" | grep -iE "Connection|client|->" | head -12 | tee -a "$REGISTRO"
anotar "   (e a lista de clientes do provedor de fontes:)"
adb shell dumpsys activity providers 2>/dev/null | sed -n '/FontsProvider/,/^  \*/p' | head -25 | tee -a "$REGISTRO"

anotar ""
anotar "8. o emulador andou matando quem?"
adb logcat -d 2>/dev/null | grep -E "ActivityManager: Killing|lowmemorykiller" | tail -25 | tee -a "$REGISTRO"

anotar ""
anotar "9. quanta memoria o emulador tem"
adb shell cat /proc/meminfo 2>/dev/null | head -3 | tee -a "$REGISTRO"

anotar ""
anotar "pronto"
ls -la prints/ | tee -a "$REGISTRO"
