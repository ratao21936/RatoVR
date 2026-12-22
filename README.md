# RatoVR
Celular Android como headset VR para SteamVR.

## Gerar APK e driver
Envie tudo ao GitHub (inclusive `.github`). Na aba **Actions**, baixe `RatoVR-apk` e `RatoVR-driver`.

## Instalar
1. Extraia `RatoVR-driver` em `pc/ratovr/` e rode `pc/INSTALAR_DRIVER.bat` como administrador.
2. Instale o APK no celular.

## Cabo USB (sem Apollo)
1. No PC: Python 3, FFmpeg e ADB no PATH. No celular: depuração USB ligada e cabo conectado.
2. Abra o SteamVR, depois `python pc/ratovr_usb.py` (para outro monitor: `python pc/ratovr_usb.py 1920 0 1920 1080`).
3. No app, toque em **Cabo USB**. O monitor capturado deve ser o escolhido em SteamVR > RatoVR > Headset.

Por cabo vão a imagem e a rotação da cabeça. Mãos e controles ainda exigem rede (Wi-Fi ou ancoragem USB).
Depois de usar o cabo, digite de novo o IP do PC para voltar ao Wi-Fi.

## Créditos
Baseado no **StormVR**, de **OLUKE** (https://github.com/oluke0f-art). Streaming: **Moonlight** e **Artemis**.

## Licença
`LICENSE`: AGPL-3.0. O README original do StormVR cita GPL-3.0; a divergência será confirmada com o autor.
Os componentes de terceiros mantêm as próprias licenças.
