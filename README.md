# Raziskovalec – Android upravitelj datotek

Popoln upravitelj datotek za Android (Kotlin + Jetpack Compose, Material 3) z dostopom do oblaka
(**Google Drive**) in strežnikov (**FTP, FTPS, SFTP**).

## Funkcije

**Lokalne datoteke**
- Brskanje po notranji shrambi, SD kartici / USB in korenskem sistemu (`/`)
- Drobtinice (breadcrumbs), zgodovina nazaj, »mapa višje«
- Seznam ali mreža, sličice slik in videov
- Razvrščanje (ime, velikost, datum, vrsta; naraščajoče/padajoče, mape najprej), skrite datoteke
- Večkratna izbira (dolg pritisk), izberi vse, obrni izbiro
- Kopiraj / izreži / prilepi, preimenuj, izbriši, nova mapa, nova datoteka
- **Koš** z obnovo in trajnim brisanjem
- Iskanje po mapi in podmapah
- **Množično preimenovanje** (vzorec `{ime}`, `{n}`, `{datum}`, najdi/zamenjaj, predogled)
- Lastnosti: velikost (tudi rekurzivno za mape), datum, dovoljenja, **MD5 / SHA-256**
- Deljenje, »Odpri z …«, namestitev APK, kopiranje poti
- Vgrajen **urejevalnik besedila** (monospace, prelom vrstic, velikost pisave); prepozna UTF-8, UTF-16 in Windows-1250 ter shrani v izvirnem kodiranju
- Vgrajen **pregledovalnik slik** (listanje, povečava s prsti, dvojni dotik)
- **Kategorije**: slike, videi, glasba, dokumenti, prenosi, arhivi, APK, nedavno, velike datoteke
- **Zaznamki** za katerokoli mapo (tudi na Drive ali strežniku)
- **Analiza shrambe**: graf zasedenosti po vrstah in seznam največjih datotek
- Svetla / temna / sistemska tema, dinamične barve (Android 12+)

**PDF in dokumenti**
- Vgrajen **bralnik PDF**: povečava do 12× z ostrim izrisom, premik v vse smeri, iskanje z označenimi zadetki, skok na stran,
  nočni način, zaščiteni dokumenti (geslo), kopiranje besedila, tiskanje, zapomni si zadnjo stran
- Orodja: združi več PDF, izvleci strani, ustvari PDF iz slik
- Predogled vsebine **DOCX, XLSX, PPTX, ODT, ODS, ODP** (brez izvirne postavitve)
- Vgrajen predvajalnik videa in glasbe (seznam predvajanja iz mape, podnapisi .srt/.vtt)
- Odpiranje datotek iz drugih aplikacij (»Odpri z Raziskovalcem«)

**Arhivi**
- Brskanje po arhivu kot po navadni mapi: predogled, iskanje in kopiranje posameznih datotek ven
- Branje: **ZIP, RAR (tudi RAR5 in večdelni), 7Z, TAR, GZ, BZ2, XZ**, tudi z geslom (ZIP, RAR, 7Z)
- Pisanje: **ZIP, 7Z** (po želji z geslom AES-256), **TAR.GZ, TAR.XZ**; tri stopnje stiskanja
- Zaščita pred »zip slip«; arhivov RAR zaradi licence ni mogoče ustvarjati

**Oblak in strežniki**
- **Google Drive**: Moj Drive, Deljeno z mano, Z zvezdico, prikaz kvote; ustvarjanje map,
  preimenovanje, premikanje, kopiranje, brisanje (v koš Drive), nalaganje (resumable upload),
  prenos; Google Dokumenti/Preglednice/Predstavitve se samodejno izvozijo v DOCX/XLSX/PPTX
- **FTP / FTPS** (eksplicitni in implicitni TLS), pasivni/aktivni način, kodiranje imen, anonimna prijava
- **SFTP** z geslom ali zasebnim ključem, zapomni si gostiteljev ključ (TOFU) in opozori ob spremembi
- Preizkus povezave pred shranjevanjem; gesla so šifrirana (EncryptedSharedPreferences / Keystore)
- **Kopiranje med poljubnimi viri**: lokalno ⇄ Drive ⇄ FTP ⇄ SFTP (kopiraj na enem mestu, prilepi na drugem)
- »Naloži datoteke sem« iz sistemskega izbirnika, »Prenesi v Prenosi«
- Odpiranje in urejanje oddaljenih datotek (samodejni prenos v predpomnilnik, shranjevanje nazaj na strežnik)
- Opravila v ozadju z napredkom (bajti, število datotek) in preklicem

## Gradnja

Zahteve: JDK 17+, Android SDK (platforma 35, build-tools 35).

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Nastavitev Google Drive

Drive uporablja Google Identity Services (`AuthorizationClient`), zato je potreben OAuth odjemalec:

1. V [Google Cloud Console](https://console.cloud.google.com/) ustvarite projekt in omogočite **Google Drive API**.
2. Nastavite **OAuth consent screen** (vrsta *External*; med testiranjem dodajte svoj račun med *Test users*).
3. Ustvarite poverilnice **OAuth client ID → Android**:
   - ime paketa: `com.androidexplorer`
   - SHA-1 prstni odtis podpisnega ključa (za debug: `./gradlew signingReport` ali
     `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`)
4. Namestite aplikacijo, na domačem zaslonu pri **Google Drive** pritisnite **Poveži** in dovolite dostop.

Odjemalčevega ID-ja ni treba vpisovati v kodo – Google ga prepozna po imenu paketa in SHA-1.

## Dovoljenja

- `MANAGE_EXTERNAL_STORAGE` (Android 11+) – dostop do vseh datotek (aplikacija ob zagonu vpraša)
- `READ/WRITE_EXTERNAL_STORAGE` – starejše različice Androida
- `INTERNET` – Drive, FTP, SFTP
- `REQUEST_INSTALL_PACKAGES` – namestitev APK datotek

## Zgradba kode

```
fs/        FileSource vmesnik in viri: LocalSource, DriveSource, FtpSource, SftpSource, CategorySource
           TaskManager (kopiranje/premikanje med viri), TrashManager, ArchiveUtil, ArchiveSource, DriveAuth
doc/       PdfDoc (izris, iskanje), PdfTools, OfficeReader (dokumenti v HTML)
data/      nastavitve, strežniške povezave (šifrirano), zaznamki
ui/        MainViewModel, zasloni (domov, brskalnik, urejevalnik, slike, koš, analiza, nastavitve)
```

## Podpisovanje

- **Razvojne gradnje (debug)** so podpisane s ključem `app/debug.keystore`, ki je v repozitoriju, zato je
  SHA-1 odtis vedno enak, ne glede na to, kje se aplikacija zgradi:

  ```
  SHA-1:   6D:D1:6B:86:43:03:D5:A0:A5:DF:CA:B0:75:F7:E7:A1:AC:35:B1:87
  SHA-256: 59:54:3A:6D:07:FD:F9:A5:30:11:11:33:C3:B0:3E:92:30:2E:DD:19:A2:3A:BC:3A:89:BF:77:89:05:3B:E5:E4
  ```

  Ta odtis vpišite v OAuth odjemalca (Android) za Google Drive. Ključ je javen in namenjen samo razvoju.

- **Izdaja (release)** se podpiše z vašim zasebnim ključem, ki ga **ne dodajajte v repozitorij**.
  V korenu projekta ustvarite `keystore.properties` (je v `.gitignore`):

  ```properties
  storeFile=release.jks
  storePassword=...
  keyAlias=...
  keyPassword=...
  ```

  ali nastavite spremenljivke okolja `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
  `RELEASE_KEY_PASSWORD`. Nato `./gradlew assembleRelease`. SHA-1 tega ključa dodajte v Cloud Console kot
  dodatnega OAuth odjemalca.

## Samodejne posodobitve

- Ob vsakem pushu na `main` GitHub Actions zgradi APK (različica `1.0.N`, kjer je N zaporedna številka
  gradnje + 100) in ga objavi kot izdajo `build-N` v GitHub Releases.
- Aplikacija ob zagonu (največ na 12 ur, izklopljivo v Nastavitvah) preveri zadnjo izdajo prek
  `api.github.com/repos/<repo>/releases/latest`. Če je novejša, ponudi prenos in odpre sistemsko namestitev.
  Ročno: Nastavitve → Posodobitve → Preveri zdaj.
- Vsi APK-ji so podpisani z istim ključem (`app/debug.keystore`), zato se nova različica namesti čez staro.
- **Repozitorij mora biti javen** (ali izdaje objavljene v javnem repozitoriju), sicer aplikacija brez
  prijave do izdaj ne more dostopati. Repozitorij za posodobitve je nastavljen v `app/build.gradle.kts`
  (`UPDATE_REPO`).
