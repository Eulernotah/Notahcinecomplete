# NOTAH TV ONLINE — App Android TV / TV Box / Firestick

Aplicativo nativo Android (Kotlin + Media3 ExoPlayer) personalizado com a identidade visual **NOTAH TV ONLINE** e os **3 DNS do seu servidor já configurados por trás**, para que o cliente digite apenas **usuário e senha**.

## O que já vem pronto no projeto

- **Identidade visual aplicada:** logo oficial na tela de Splash e Login, ícones de aplicativo em todas as resoluções (`mdpi` a `xxxhdpi`) e banner oficial de Android TV / TV Box (`320×180`).
- **3 DNS configurados com failover automático** em `app/src/main/java/com/notahtv/online/config/DnsConfig.kt`:
  - `http://dns2.ppblack.com`
  - `http://dns.pulseblack.cc`
  - `http://dns.pulsepp.com`
- **DNS remoto opcional:** se quiser trocar de DNS no futuro sem gerar novo APK, hospede o arquivo `dns-config.example.json` (no GitHub Raw, Cloudflare Pages ou seu servidor) e cole o link na constante `REMOTE_DNS_URL` em `DnsConfig.kt`.
- **Navegação por controle remoto (D-pad) e toque:** foco visual em laranja/dourado para TV Box, Android TV, Firestick e celulares/tablets.
- **Módulos completos (API Xtream Codes):** Login com verificação de validade, TV ao Vivo com categorias e busca, Filmes (VOD), Séries com temporadas/episódios e Player ExoPlayer em tela cheia com reconexão automática e troca de canal pelas setas Cima/Baixo do controle.

---

## Como gerar o APK grátis pela nuvem (sem instalar Android Studio)

1. Crie uma conta gratuita no [GitHub](https://github.com) e clique em **New repository** (pode marcar como **Private**).
2. Extraia o ZIP `NotahTVOnline-AndroidTV.zip` e envie todos os arquivos da pasta `NotahTVOnline` para esse repositório (incluindo a pasta oculta `.github/workflows/build-apk.yml`).
3. No repositório no GitHub, abra a aba **Actions**.
4. Clique em **Compilar APK - NOTAH TV ONLINE** e depois em **Run workflow** (ou aguarde o disparo automático ao enviar os arquivos).
5. Quando o build ficar verde (leva cerca de 2 a 4 minutos), clique na execução e baixe o arquivo **NotahTVOnline-APK** na seção **Artifacts**.
6. Descompacte o artifact baixado: dentro dele estará o `app-debug.apk` já assinado e pronto para instalar na TV Box, Android TV ou Firestick (você pode renomear para `NotahTVOnline.apk`).

---

## Como gerar o APK pelo Android Studio (opcional)

1. Instale o [Android Studio](https://developer.android.com/studio) (com JDK 17 e Android SDK 34).
2. Extraia `NotahTVOnline-AndroidTV.zip` e abra a pasta `NotahTVOnline` no Android Studio.
3. Aguarde a sincronização do Gradle terminar.
4. No menu superior, vá em **Build → Build Bundle(s) / APK(s) → Build APK(s)** (ou **Generate Signed Bundle / APK** para assinar com sua chave de produção).

---

## Como instalar na TV Box / Android TV / Firestick

- **Pelo app Downloader (código curto):** suba o `.apk` em um link direto (ex.: Google Drive público, Cloudflare R2 ou servidor próprio), gere um código curto ou digite a URL no app Downloader da TV Box e instale (habilitando "Fontes desconhecidas").
- **Por pendrive:** copie o `.apk` para um pendrive, conecte na TV Box e abra pelo gerenciador de arquivos.
- **Via cabo/rede (ADB):** `adb install -r NotahTVOnline.apk`
