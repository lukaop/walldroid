# Walldroid — Design Document (v1)

**Data:** 2026-12-06  
**Repositório:** `lukaop/walldroid`  
**Plataforma:** Android nativo (Kotlin + Jetpack Compose + Material 3)  
**Tamanho do trabalho:** Projeto completo (app novo a partir de repositório vazio)

---

## 1. Intenção e Porquê

Aplicativos padrão de galeria e o seletor nativo de papel de parede do Android obrigam o usuário a recortar uma imagem "no escuro": não mostram onde a barra de status, o furo de câmera, o relógio da tela de bloqueio e a dock do launcher vão ficar por cima da imagem. O resultado comum é o assunto principal ficar tampado pela dock ou pelo relógio, ou fotos horizontais/artes precisarem ser cortadas à força.

**Walldroid** resolve isso permitindo escolher uma imagem, enquadrá-la em escala real (1:1) diretamente na tela do aparelho com preview das camadas da **Homescreen** e da **Lockscreen**, e gerar/aplicar um papel de parede nas dimensões exatas da tela respeitando DPI, barra de status e posição calibrada da dock.

---

## 2. Objetivos, Não-Objetivos e Anti-Objetivos

### Objetivos (v1)
- **Leitura automática do aparelho atual:** detectar resolução física em pixels (`WindowMetrics`), DPI (`DisplayMetrics`), altura da barra de status, recortes de câmera (`DisplayCutout`) e barra de navegação (`WindowInsets`).
- **Calibração salva para o aparelho atual (Opção A):** permitir ajustar e salvar localmente medidas que o Android não expõe (altura e margem inferior da dock na Homescreen; posição/altura do relógio e área inferior de atalhos na Lockscreen).
- **Preview fiel de Homescreen e Lockscreen:**
  - Camadas vetoriais simuladas por padrão (barra de status na altura real + dock na Home; barra de status + relógio/atalhos na Lockscreen).
  - **Sobreposição opcional de print da própria tela** (Home e/ou Lockscreen) com opacidade ajustável — útil tanto para calibrar exatamente em cima do launcher real quanto para ver ícones/widgets reais durante o enquadramento.
- **Dois modos de enquadramento:**
  - **Tela cheia (Fill/Crop):** zoom por pinça + arraste preenchendo 100% da tela.
  - **Encaixar (Fit):** exibe a imagem inteira sem cortar — encaixada na **tela inteira** ou na **área útil** (entre barra de status e dock na Home; abaixo do relógio e acima dos atalhos na Lockscreen) — preenchendo as sobras com **desfoque da própria imagem** ou **cor sólida** (cor predominante automática ou paleta simples).
- **Mesmo wallpaper ou um para cada tela:** aplicar o mesmo enquadramento em ambas as telas, ou desvincular para escolher imagem/recorte/modo independente para Homescreen e Lockscreen.
- **Múltiplas entradas de imagem:** escolher imagem dentro do app (Photo Picker) ou receber imagens diretamente pelo menu **Compartilhar** e **Usar como papel de parede** da Galeria/outros apps do Android.
- **Aplicar direto e salvar na galeria:** aplicar via `WallpaperManager` (Tela inicial, Tela de bloqueio ou Ambas) e opção de exportar o resultado final para a Galeria.

### Não-Objetivos (v1)
- Gerenciador de perfis para outros dispositivos / exportação para modelos terceiros (fica para uma futura v2 / Opção B).
- Persistir a última foto/edição após fechar o app (sessão de edição é temporária; apenas a calibração e os prints de guia do aparelho ficam salvos).
- Papéis de parede com rolagem horizontal / parallax entre múltiplas páginas da home (v1 foca em papel de parede estático 1:1).
- Edição fotográfica (filtros, ajustes de cor/exposição, texto, stickers), live wallpapers/vídeos ou catálogo online de wallpapers.
- Contas de usuário, sincronização em nuvem, analytics ou anúncios.

### Anti-Objetivos (falhas inaceitáveis mesmo que o app compile)
- **Desalinhamento entre preview e resultado final:** a imagem aplicada ou salva deslocar, cortar ou escalar diferente do que o usuário alinhou na tela.
- **Guias vazando para o wallpaper:** qualquer elemento da camada de preview (barra simulada, linhas guia ou print do usuário) aparecer no `Bitmap` aplicado/salvo.
- **Queda por falta de memória (`OutOfMemoryError`):** abrir fotos modernas de 12–50 MP não pode derrubar o app nem travar gestos.
- **Controles tampando o que o usuário está alinhando:** barras fixas cobrindo permanentemente a dock ou a barra de status enquanto o usuário posiciona a imagem.

---

## 3. Restrições Técnicas e de Plataforma

- **Android não expõe layout do launcher nem da lockscreen:** apps de terceiros não conseguem ler altura/posição da dock, ícones reais da home nem a geometria real do relógio da lockscreen. Apenas dimensões físicas da tela, DPI e `WindowInsets` do sistema são acessíveis. Por isso a calibração manual + sobreposição opcional de screenshot é essencial.
- **SDK e ambiente:**
  - *(Decisão proposta pelo agente)* `minSdk = 26` (Android 8.0), `compileSdk = 36`, `targetSdk = 36`, Kotlin + Jetpack Compose + Material 3, OpenJDK 21, Gradle.
  - *(Decisão proposta pelo agente)* Orientação travada em retrato (`portrait`) na v1 para manter correspondência 1:1 com o papel de parede de smartphones.
- **Permissões mínimas:**
  - `<uses-permission android:name="android.permission.SET_WALLPAPER" />` (permissão normal de instalação, sem prompt em runtime).
  - Seleção interna de imagens (wallpapers e prints de guia) via **Android Photo Picker** (`ActivityResultContracts.PickVisualMedia`), sem precisar de permissão de leitura de armazenamento.
  - Entradas externas via Intent Filters na `MainActivity` (`launchMode="singleTop"` com suporte a `onNewIntent`):
    - `android.intent.action.SEND` (`image/*`, lendo `EXTRA_STREAM`) — menu **Compartilhar**;
    - `android.intent.action.ATTACH_DATA` (`image/*`, lendo `intent.data`) — menu **Usar como papel de parede**;
    - `android.intent.action.SET_WALLPAPER` *(decisão proposta pelo agente)* — lista o Walldroid no seletor do sistema "Alterar papel de parede" abrindo o editor pronto para escolher foto.
    - Todas as URIs recebidas externamente são lidas via `ContentResolver` usando o `FLAG_GRANT_READ_URI_PERMISSION` concedido pelo app remetente (com tratamento gracioso de `SecurityException` se a URI expirar).
  - Salvar na Galeria: via `MediaStore.Images.Media` (`Pictures/Walldroid`) em API 29+ (sem permissão) e fallback via Storage Access Framework (`ActivityResultContracts.CreateDocument`) em API 26–28 *(decisão proposta pelo agente para evitar fluxo de `WRITE_EXTERNAL_STORAGE`)*.
- **Persistência (calibração permanente, sessão temporária):**
  - **Calibração e prints de guia:** salvos localmente de forma permanente. Como URIs do Photo Picker frequentemente não aceitam `takePersistableUriPermission` entre reinicializações, ao escolher um print de guia (Home ou Lockscreen) o app copia uma versão redimensionada para `context.filesDir` (`overlay_home.jpg` / `overlay_lock.jpg`) e apaga o arquivo se o usuário remover o print.
  - **Sessão de edição de wallpaper:** temporária em memória (`ViewModel`). Permanecendo em memória durante troca rápida de apps (ex.: aplicar → conferir na Home → voltar para ajustar), mas sem copiar fotos originais de 12–50 MP para `filesDir`; ao encerrar o processo e reabrir pelo ícone, o editor inicia limpo.
- **Comportamento do `WallpaperManager`:** launchers modernos podem aplicar animação leve de zoom ao abrir/fechar apps. O app gera o `Bitmap` exatamente nas dimensões físicas máximas da tela (`WindowMetrics.bounds`), chama `suggestDesiredDimensions(widthPx, heightPx)` e aplica com `setBitmap(bitmap, null, true, flags)`.

---

## 4. Abordagens Consideradas

### Abordagem 1 — Canvas 1:1 em tela cheia (edge-to-edge) com motor de geometria compartilhado *(Escolhida)*
- **Resumo:** editor em tela única edge-to-edge ocupando 100% da tela real do aparelho; controles em pílulas flutuantes que recolhem/esmaecem automaticamente durante gestos de arraste/pinça e alternam visibilidade com 1 toque. Um único módulo puro em Kotlin (`WallpaperTransform`) dirige tanto o preview no Compose quanto o render final em `android.graphics.Canvas`. Dependências mínimas (AndroidX/Compose/APIs nativas).
- **Trade-offs:** exige área segura nos controles inferiores para não brigar com gestos do sistema, mas entrega alinhamento 1:1 imediato atrás do furo de câmera e barra de status reais, APK enxuto e geometria 100% testável na JVM.

### Abordagem 2 — Preview em miniatura (frame reduzido) + controles fixos + modo Preview 1:1
- **Resumo:** exibe um frame reduzido do celular (~70% da tela) cercado por barras fixas, com botão separado para abrir tela cheia 1:1.
- **Trade-offs:** evita colisão dos controles com a dock durante a edição e antecipa a UI para perfis multi-dispositivo (v2), mas quebra a sensação de alinhar diretamente 1:1 atrás dos recortes reais do telefone.

### Abordagem 3 — Biblioteca de crop pronta (`uCrop` / `Android-Image-Cropper`) + fluxo em etapas separadas
- **Resumo:** delegar o recorte a biblioteca de terceiros e separar "recortar" de "pré-visualizar".
- **Por que foi descartada:** bibliotecas de crop só recortam *dentro* da imagem — conflitam diretamente com o modo *Encaixar na área útil com fundo desfocado/cor sólida*, com troca ao vivo de overlay Home/Lockscreen e com sobreposição de print.

**Por que a Abordagem 1 venceu:** escolhida pelo usuário por priorizar a fidelidade imediata 1:1 no próprio aparelho com o mínimo de atrito e complexidade, mantendo o motor de geometria desacoplado caso perfis de outros dispositivos entrem numa v2.

---

## 5. Desenho do Produto

### 5.1 Estrutura da Tela Principal (Editor 1:1 Edge-to-Edge)
O app usa `enableEdgeToEdge()` com barras do sistema transparentes e `layoutInDisplayCutoutMode = SHORT_EDGES` (ou `ALWAYS` em API 30+). As camadas empilhadas da base ao topo são:

1. **Camada de fundo** *(visível quando a imagem não cobre 100% da tela, ex.: modo Encaixar)*:
   - Cor sólida (cor predominante extraída da imagem por padrão, ou cor escolhida numa paleta compacta incluindo preto, cinza escuro, branco e predominante) **ou** versão desfocada da própria imagem cobrindo a tela toda (fill).
2. **Camada da imagem do wallpaper:**
   - Renderizada conforme a geometria de `WallpaperTransform`.
   - Gestos: arrastar (pan), pinça (zoom) e toque duplo (reseta para o enquadramento padrão do modo ativo).
3. **Camada de preview/guias** *(exclusiva da tela; nunca entra no render final)*:
   - **Modo Simulado (padrão):**
     - Faixa da barra de status na altura real (`statusBarPx`) + contorno discreto do recorte de câmera (`DisplayCutout`), se existir.
     - Na aba **Tela inicial:** faixa semitransparente da dock na posição/altura calibrada com 4–5 espaços sutis de ícones + linha tracejada discreta da área útil (destacada ao arrastar ou no modo *Encaixar na área útil*).
     - Na aba **Tela de bloqueio:** bloco simulado de relógio/data na posição e altura calibradas + 2 círculos discretos de atalhos inferiores acima da barra de navegação.
   - **Modo Print:** exibe o screenshot importado para a aba ativa (Tela inicial ou Bloqueio) sobre a imagem com a opacidade configurada (0%–80%, padrão 45%), opcionalmente com as linhas de área útil visíveis durante calibração.
   - **Modo Oculto:** esconde todas as guias para inspeção limpa da imagem.
4. **HUD Flutuante (controles mínimos):**
   - **Auto-ocultação durante gesto:** enquanto o usuário arrasta ou dá pinça, o HUD fica translúcido/recolhido para não cobrir status bar nem dock; volta ao soltar.
   - **Preview limpo com 1 toque:** um toque simples no canvas esconde/mostra o HUD (mantendo a camada de preview ativa escolhida).
   - **Barra superior** *(posicionada abaixo de `statusBarPx`)*:
     - Seletor segmentado **Tela inicial | Bloqueio** (alterna qual preview está visível e, quando desvinculado, qual slot está sendo editado).
     - Botão de vínculo **Igual nas duas / Independente** (ícone de corrente).
     - Botão cíclico de overlay (**Simulado / Print / Oculto**).
   - **Barra inferior compacta** *(posicionada acima de `navBarPx` com margem de respiro)*:
     - **Foto:** abre o Photo Picker para escolher/trocar a imagem do slot ativo (ou de ambos quando vinculados).
     - **Enquadrar:** alterna/escolhe entre **Tela cheia**, **Encaixar tela** e **Encaixar área útil**.
     - **Fundo:** *(ativo nos modos Encaixar; também acessível para configurar fundo)* abre painel compacto para alternar **Desfoque** (com slider de intensidade) ou **Cor sólida** (predominante + paleta básica).
     - **Calibrar:** abre a folha de calibração do aparelho.
     - **Aplicar:** abre a folha de aplicação/salvamento.

### 5.2 Estado Inicial e Entrada por Intents Externos
- **Abertura normal (nova sessão):** como a sessão é temporária, toda abertura limpa do app (sem imagem em memória) exibe um fundo escuro com o overlay simulado ativo e um botão central **"Escolher imagem"** (além do acesso rápido a **Calibrar**).
- **Chegada de imagem externa (`ACTION_SEND` / `ACTION_ATTACH_DATA`):** *(decisão proposta pelo agente)*
  - Se o editor estiver **Vinculado**, carrega a imagem no slot compartilhado e reseta o enquadramento para o padrão do modo ativo.
  - Se já houver uma sessão aberta em modo **Independente** (`onNewIntent`), carrega a imagem na **aba ativa** (Tela inicial ou Bloqueio) sem sobrescrever a outra aba.
  - Quando aberto via `ACTION_ATTACH_DATA`, após aplicar o papel de parede com sucesso o app define `setResult(Activity.RESULT_OK)` e permanece aberto com `Snackbar` de confirmação (caso o usuário queira ajustar ainda mais ou aplicar na outra tela).

### 5.3 Fluxo Vinculado vs. Independente (Home e Lockscreen)
- **Vinculado (padrão):** há uma única configuração ativa (`imagem`, `modo`, `zoom`, `offset`, `fundo`). Trocar entre as abas **Tela inicial** e **Bloqueio** muda **apenas o overlay de preview**, nunca o bitmap renderizado — garantindo paridade exata entre preview e resultado final.
  - **Regra determinística para `FIT_SAFE_AREA` no modo Vinculado *(decisão proposta pelo agente)*:** tanto no preview (em qualquer uma das duas abas) quanto ao aplicar/salvar (**Tela inicial**, **Bloqueio**, **Ambas** ou **Salvar na Galeria**), o modo `FIT_SAFE_AREA` usa sempre a **área útil da Homescreen (`homeSafeArea`)** como referência única. Assim, ao trocar para a aba **Bloqueio** ainda vinculado, você vê exatamente se o relógio da lockscreen cobre ou não aquele bitmap único — com uma dica discreta de 1 linha sugerindo **Desvincular** caso queira um enquadramento separado para a área útil da lockscreen.
- **Independente ("Um pra cada"):**
  - Ao **desvincular**, o estado atual é clonado para `homeState` e `lockState`. Se o modo ativo for `FILL_SCREEN` ou `FIT_SCREEN`, ambos mantêm exatamente o mesmo `(scale, offsetX, offsetY)` visual; se o modo ativo for `FIT_SAFE_AREA`, `homeState` mantém a referência `homeSafeArea` e `lockState` é reencaixado automaticamente em `lockSafeArea` (`scale = 1f, offset = 0, 0`) para já livrar o relógio da lockscreen *(decisão proposta pelo agente)*.
  - Cada aba permite escolher uma imagem diferente (ou manter a mesma com recorte/modo diferente).
  - Ao **re-vincular**, o estado da aba ativa passa a ser o estado compartilhado *(decisão proposta pelo agente)*.

### 5.4 Calibração do Aparelho (Folha Modal)
- **Informações detectadas (somente leitura):** mostra resumo real do aparelho (ex.: `1080 × 2400 px • 420 dpi • Status 36 dp • Nav 24 dp`).
- **Controles de Homescreen** *(preview atualiza ao vivo atrás da folha com scrim leve/translúcido)*:
  - Altura da dock (`dp`, padrão `96 dp`).
  - Margem inferior da dock (`dp`, padrão `navBarHeightDp + 16 dp`).
  - Botão **Importar print da Homescreen** / remover print + slider de opacidade (`0%–80%`, padrão `45%`).
- **Controles de Lockscreen:**
  - Distância do topo até o relógio (`dp`, padrão `statusBarHeightDp + 56 dp`).
  - Altura do bloco do relógio (`dp`, padrão `120 dp`).
  - Margem inferior dos atalhos (`dp`, padrão `navBarHeightDp + 72 dp`).
  - Botão **Importar print da Lockscreen** / remover print + slider de opacidade (`0%–80%`, padrão `45%`).
- **Persistência:** salva automaticamente em `SharedPreferences` local do aparelho. Inclui botão **Restaurar padrões**.

### 5.5 Motor de Geometria Compartilhado (`WallpaperTransform`) e Renderização
Para garantir paridade exata (pixel a pixel) entre o que aparece na tela e o arquivo aplicado/salvo:

- **Modelo puro em Kotlin (sem dependência de Android UI, testável na JVM):**
  - `DeviceMetrics(widthPx, heightPx, densityDpi, density, statusBarPx, navBarPx)`
  - `SafeAreaRect(left, top, right, bottom)` derivado de `DeviceMetrics` + `CalibrationConfig`:
    - **Homescreen:** `top = statusBarPx`, `bottom = heightPx - dockBottomMarginPx - dockHeightPx`, `left = 0`, `right = widthPx`.
    - **Lockscreen:** `top = lockClockTopPx + lockClockHeightPx`, `bottom = heightPx - lockBottomInsetPx`, `left = 0`, `right = widthPx`.
    - Guard de sanidade: se o usuário calibrar valores extremos que invertam `top >= bottom`, faz clamp mantendo uma área útil mínima válida (ex.: pelo menos `20%` da altura da tela).
  - `FramingMode`: `FILL_SCREEN`, `FIT_SCREEN`, `FIT_SAFE_AREA`.
  - `TransformState(scale = 1f, offsetX = 0f, offsetY = 0f)` onde:
    - `scale = 1f` corresponde exatamente à escala base do `FramingMode` (em `FILL_SCREEN`, `max(targetW/srcW, targetH/srcH)`; em `FIT_SCREEN`, `min(targetW/srcW, targetH/srcH)`; em `FIT_SAFE_AREA`, `min(safeW/srcW, safeH/srcH)`).
    - `offsetX`, `offsetY` estão em pixels do espaço-alvo (`targetW × targetH`), relativos ao centro do retângulo de referência (`screenRect` para `FILL_SCREEN`/`FIT_SCREEN`, `safeRect` para `FIT_SAFE_AREA`).
  - Regras de clamp:
    - `FILL_SCREEN`: `scale` em `[1f, 5f]`; `offsetX/Y` limitados para que a imagem nunca deixe borda vazia visível.
    - `FIT_SCREEN` e `FIT_SAFE_AREA`: `scale` em `[0.5f, 5f]`; `offsetX/Y` limitados de modo que a imagem continue parcialmente dentro da tela (não suma para fora da tela).
  - Uma única função pura `computeDrawRect(...) -> RectF` produz o retângulo exato de desenho da imagem no espaço `widthPx × heightPx`, usada tanto pelo Compose Canvas quanto pelo renderizador final.

- **Pipeline de imagem e desfoque (sem OOM e idêntico em API 26–36):**
  - **Orientação EXIF:** respeitada em toda decodificação (via `ImageDecoder` em API 28+ ou `BitmapFactory` + `ExifInterface` em API 26–27).
  - **Preview:** decodifica `Bitmap` redimensionado para no máximo o lado maior da tela (com margem segura para zoom leve ou re-decodificação sob demanda, mantendo consumo baixo de RAM).
  - **Desfoque de fundo:** gera uma cópia reduzida da imagem (ex.: lado maior `~160–256 px`), aplica StackBlur puro em Kotlin (~40 linhas, sem RenderScript nem JNI) com o raio proporcional ao slider do usuário, e desenha esticada com filtro bilinear preenchendo a tela. Como o **mesmo bitmap desfocado** é usado no preview e no export, o resultado visual é 100% idêntico do Android 8 ao Android 16.
  - **Cor predominante automática:** amostra a mesma cópia reduzida (média ponderada/quantização simples sem biblioteca extra como Palette, ou `androidx.palette` se preferível — deixado ao construtor).
  - **Renderização final (offscreen em `Dispatchers.Default`/`IO`):** cria `Bitmap(widthPx, heightPx, ARGB_8888)`, desenha o fundo (cor sólida ou blur), decodifica a imagem fonte em resolução adequada ao zoom aplicado (usando `inSampleSize` calculado para não desperdiçar memória nem perder nitidez) e desenha no `RectF` retornado por `computeDrawRect(...)`.

### 5.6 Folha de Aplicação e Salvamento
- Opções claras em uma folha inferior compacta:
  - **Aplicar na Tela Inicial** (`FLAG_SYSTEM`)
  - **Aplicar na Tela de Bloqueio** (`FLAG_LOCK`)
  - **Aplicar em Ambas** (se vinculado: um render aplicado com `FLAG_SYSTEM | FLAG_LOCK`; se independente: renderiza e aplica `homeState` em `FLAG_SYSTEM` e `lockState` em `FLAG_LOCK`)
  - **Salvar na Galeria** (salva o wallpaper da aba ativa em PNG de alta qualidade — ou JPEG 95% — com nome legível contendo timestamp e alvo, ex.: `Walldroid_home_20261206_1640.png`)
- Feedback imediato: indicador de progresso durante o render/aplicação e `Snackbar` de confirmação ou erro legível (ex.: se o sistema negar alteração de papel de parede ou faltar espaço).

---

## 6. O Que Fica a Cargo do Construtor

- Estrutura inicial do projeto Android/Gradle em `lukaop/walldroid` (ex.: pacote `com.lukaop.walldroid`, versões exatas de AGP, Kotlin, Compose BOM e wrapper compatíveis com OpenJDK 21 / Android SDK 36).
- Organização interna de pacotes/arquivos, arquitetura de estado (`ViewModel` + `StateFlow` ou state holder simples) e escolha entre extração própria de cor dominante ou `androidx.palette:palette-ktx`.
- Detalhes visuais finos do tema Material 3 (esquema escuro padrão para destacar o wallpaper, paleta de cores sólidas, ícones Material, espaçamentos e animações de fade do HUD).
- Formato exato do arquivo salvo na galeria (PNG vs JPEG 95%) e estratégia de testes (testes unitários JVM cobrindo toda a matemática de `WallpaperTransform`, clamp, safe area, StackBlur e render/calibração, mais build verificado com `./gradlew testDebugUnitTest assembleDebug`).
- Textos da interface em português do Brasil (`res/values/strings.xml`, facilitando tradução futura).
