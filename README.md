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
- Stiskanje v ZIP in razširjanje ZIP (s predogledom vsebine in zaščito pred »zip slip«)
- Lastnosti: velikost (tudi rekurzivno za mape), datum, dovoljenja, **MD5 / SHA-256**
- Deljenje, »Odpri z …«, namestitev APK, kopiranje poti
- Vgrajen **urejevalnik besedila** (monospace, prelom vrstic, velikost pisave)
- Vgrajen **pregledovalnik slik** (listanje, povečava s prsti, dvojni dotik)
- **Kategorije**: slike, videi, glasba, dokumenti, prenosi, arhivi, APK, nedavno, velike datoteke
- **Zaznamki** za katerokoli mapo (tudi na Drive ali strežniku)
- **Analiza shrambe**: graf zasedenosti po vrstah in seznam največjih datotek
- Svetla / temna / sistemska tema, dinamične barve (Android 12+)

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
           TaskManager (kopiranje/premikanje med viri), TrashManager, ArchiveUtil, DriveAuth
data/      nastavitve, strežniške povezave (šifrirano), zaznamki
ui/        MainViewModel, zasloni (domov, brskalnik, urejevalnik, slike, koš, analiza, nastavitve)
```
