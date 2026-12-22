# VR Rato v1

## Gerar o APK
**GitHub (sem instalar nada):** crie um repositório, envie todo o conteúdo desta pasta
(inclusive `.github`), abra a aba **Actions** e baixe o artefato `VrRato-apk`.

**Android Studio:** abra a pasta e clique em Run.

## Controles
| Ação | Mão | Controle | Celular |
|---|---|---|---|
| Mover cursor | indicador | analógico | - |
| Clicar | pinça (polegar + indicador) | A / R2 | toque na tela |
| Menu | botão MENU | B / Start | volume - |
| Recentralizar | fechar e abrir o menu | Y | volume + |

## Tela única
No menu, toque em **Tela única** para usar sem VR box (a escolha fica salva).
Nesse modo, tocar na tela clica onde o dedo encostar.

## Limites da v1
- Abrir um app sai do VR (ele aparece em tela normal).
- Imagem igual nos dois olhos (sem profundidade 3D).
- Joy-Con: só botões e analógico; sem movimento.

## Próximos passos (v2)
1. Apps dentro de janela flutuante: VirtualDisplay + Shizuku para abrir o app nele e injetar toques.
2. Trocar o desenho em Canvas por OpenGL (mais FPS).
3. Controle por movimento.
