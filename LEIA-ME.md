# Avalia 99

**Status:** código não compilado nem testado em aparelho.

## Gerar o APK
- Android Studio: abra a pasta, aguarde o Sync, Build > Build APK(s). Saída: app/build/outputs/apk/debug/
- Ou GitHub: envie o conteúdo da pasta (inclusive .github) a um repositório, abra Actions > APK e baixe o artefato.

## Instalar no S24 Ultra
1. Copie o APK e toque nele; permita "Instalar apps desconhecidos". Se o Auto Blocker impedir: Configurações > Segurança e privacidade > Bloqueador automático (desative só durante a instalação).
2. Abra, toque INICIAR e ative "Aparecer na parte superior"; volte e toque INICIAR de novo.
3. Permita notificações e a captura da TELA INTEIRA.
4. Configurações > Apps > Avalia 99 > Bateria > Sem restrições.

## Teste
- Abra a 99, saia e volte; confira a notificação e a janela.
- Bloqueie a tela: se o Android encerrar a captura, deve aparecer "Captura encerrada".
- Pare pela notificação.
- CPU/memória: Android Studio > Profiler.

## Limites
- O leitor avalia cada cartão visível com preço e dois trechos (embarque e entrega). Cartões cortados ou cancelados são ignorados.
- "Serviço extra" é considerado já incluído no preço principal.
- Se a janela cobrir uma oferta, arraste-a.
- Use em modo retrato. Se a 99 bloquear capturas, a imagem virá preta e não há contorno.
- A janela só aparece quando há oferta reconhecida.

## Lalamove (1.1)
- Na lista: selo com ESTIMATIVA pelos bairros. No pedido aberto: coleta + entrega da tela.
- Não há tempo na tela, então o julgamento é só por R$/km.
- Pedido agendado não mostra a distância até a coleta: aparece "SEM A BUSCA • CONFIRA".
- Role até o preço se ele não estiver visível.
