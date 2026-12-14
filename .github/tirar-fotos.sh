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

foto() {
  adb exec-out screencap -p > "prints/$1.png"
  anotar "  foto: prints/$1.png ($(stat -c%s "prints/$1.png") bytes) tela=$(adb shell dumpsys activity activities | grep -m1 'topResumedActivity' | sed 's/.*u0 //;s/ .*//')"
}

quebrou() {
  local achado
  achado=$(adb logcat -d -b crash 2>/dev/null | grep -A 12 "$PACOTE" | tail -40)
  if [ -n "$achado" ]; then
    anotar "  !! QUEBROU:"
    echo "$achado" | tee -a "$REGISTRO"
  fi
}

anotar "instalando do zero, como num celular novo"
adb uninstall "$PACOTE" >/dev/null 2>&1
adb install -r menu-facil-celular.apk 2>&1 | tee -a "$REGISTRO"
adb shell pm grant "$PACOTE" android.permission.POST_NOTIFICATIONS 2>&1 | tee -a "$REGISTRO"
adb logcat -c

anotar ""
anotar "1. abertura (splash do sistema + nossa tela de carregamento)"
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
# nao e exportada, entao o am start pode ser recusado; a saida diz qual foi
adb shell am start -n "$PACOTE/.TelaDaImpressora" 2>&1 | tee -a "$REGISTRO"
sleep 4
foto 4-impressora

anotar ""
anotar "5. fechar e abrir de novo, ainda sem login"
adb shell am force-stop "$PACOTE"
sleep 2
adb logcat -c
adb shell am start -n "$PACOTE/.TelaDoPainel" 2>&1 | tee -a "$REGISTRO"
sleep 25
foto 5-reabrindo
quebrou

anotar ""
anotar "o que o aplicativo disse ao longo do caminho:"
adb logcat -d 2>/dev/null | grep -iE "menufacil|AndroidRuntime" | tail -40 | tee -a "$REGISTRO"

anotar ""
anotar "pronto"
ls -la prints/ | tee -a "$REGISTRO"
