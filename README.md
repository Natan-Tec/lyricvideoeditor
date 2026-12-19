# Lyric Video Editor

Editor de vídeos de letra (lyric video) que roda direto no navegador (Chrome/Edge).

- Cole título e letra, sincronize tocando Enter durante a música
- Estilo de texto, animações de entrada/saída (presets e keyframes próprios)
- Imagem ou vídeo de fundo, áudio (mp3, wav...)
- Exporta de 360p a 1080p

## Android

App em Kotlin na pasta `android/`. O APK é gerado pelo GitHub Actions (workflow **Android APK**, artefato `LyricVideoEditor-apk`). A lógica de tempos e animações fica em `android/core`, sem dependência de Android, para o futuro app de desktop.

## Versões

- **v2** (`index.html`): versão atual, com efeito karaokê (com tempo por linha e editor de curva de velocidade do preenchimento: pontos arrastáveis, curvas salvas com nome e aplicação a várias linhas), onda do áudio com marcas arrastáveis, velocidade 0.5x/0.75x para sincronizar, desfazer marca, ajuste fino, botão Novo projeto (zera tudo, salvo ou não), importar e exportar `.slja` do Louvor JA (letras, tempos e áudio, com telas limpas nos trechos instrumentais; também por arrastar e soltar), importar/exportar `.lrc`, exportar `.srt`, deslocar todos os tempos, temas prontos, brilho, caixa atrás do texto, alinhamento, espaçamento de letras, vinheta, zoom lento (Ken Burns) e contagem 3-2-1.
- **v1** (`v1.html`): versão original, mais simples.

Há um botão no topo de cada versão para trocar entre elas. O projeto (letra, tempos e estilo) é compartilhado entre as duas no mesmo navegador. Mantenha os dois arquivos na mesma pasta para o botão funcionar.

Uso: abra a página do GitHub Pages ou o `index.html`.

---

© 2026 Pixel Shell. Todos os direitos reservados.

O Lyric Video Editor e seu código-fonte são propriedade da Pixel Shell. Não é permitido copiar, redistribuir ou vender este software, no todo ou em parte, sem autorização prévia por escrito.

Os vídeos criados com o editor pertencem a quem os criou. As músicas, letras, imagens e vídeos usados neles continuam protegidos por seus respectivos direitos autorais, e o uso é de responsabilidade do usuário.
