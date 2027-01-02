# Raziskovalec – Android upravitelj datotek

Popoln upravitelj datotek za Android (Kotlin + Jetpack Compose, Material 3) z dostopom do oblaka
(**Google Drive**) in strežnikov (**FTP, FTPS, SFTP**).

## Funkcije

**Lokalne datoteke**
- Brskanje po notranji shrambi, SD kartici / USB in korenskem sistemu (`/`), seznam ali mreža, sličice
- Razvrščanje, filtri po vrsti datotek, skrite datoteke, iskanje med tipkanjem
- Večkratna izbira, kopiraj / premakni / preimenuj / izbriši; ob enakih imenih izbira: obdrži oboje, preskoči, zamenjaj
- **Množično preimenovanje** s predlogo (`{ime}`, `{n}`, `{datum}`), iskanjem in zamenjavo ter predogledom
- **Koš** z razveljavitvijo, obnovo in samodejnim praznjenjem (velja za notranjo shrambo)
- **Arhivi**: brskanje in razširjanje ZIP, RAR (tudi RAR5), 7Z, TAR, GZ, BZ2, XZ; ustvarjanje ZIP in 7Z (tudi z geslom, AES-256), TAR.GZ in TAR.XZ
- **PDF**: vgrajen bralnik z iskanjem, gesli, nočnim načinom in tiskanjem; združevanje, izvleček strani, slike v PDF
- Predogled dokumentov **DOCX, XLSX, PPTX, ODT, ODS, ODP**; odpiranje datotek iz drugih aplikacij
- **Čiščenje**: dvojniki (primerjava vsebine) in prazne mape
- **Dve plošči** za kopiranje in premikanje med mapami
- Vgrajen **predvajalnik** glasbe in videa, pregledovalnik **slik**, **urejevalnik besedila**
- Lastnosti: velikost, mere slike, podatki o APK, dovoljenja, **MD5 / SHA-256**
- **Kategorije**, nedavne datoteke, **priljubljene** mape (tudi na Drive ali strežniku), **analiza shrambe**
- Svetla / temna / povsem črna tema, izbira barve, dinamične barve (Android 12+)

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
- Opravila tečejo v ozadju z obvestilom, hitrostjo, preostalim časom in preklicem

## Gradnja

Zahteve: JDK 17+, Android SDK (platforma 35, build-tools 35).

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Nastavitev Google Drive

**Zakaj je to potrebno?** Google nobeni aplikaciji ne dovoli dostopa do Drive, dokler je njen razvijalec ne
prijavi v svojem Google računu. Pri aplikacijah iz trgovine to namesto uporabnika opravi razvijalec; tu ste
razvijalec vi. Prijava se naredi **enkrat**, ne na vsakem telefonu. Vse ostalo deluje tudi brez nje.

1. V [Google Cloud Console](https://console.cloud.google.com/) ustvarite projekt in omogočite **Google Drive API**.
2. Nastavite **OAuth consent screen** (vrsta *External*; med testiranjem dodajte svoj račun med *Test users*).
3. Ustvarite poverilnice **OAuth client ID → Android**:
   - ime paketa: `com.androidexplorer`
   - SHA-1: `6D:D1:6B:86:43:03:D5:A0:A5:DF:CA:B0:75:F7:E7:A1:AC:35:B1:87` (velja za APK-je iz izdaj; glej *Podpisovanje*)
4. Namestite aplikacijo, na domačem zaslonu pri **Google Drive** pritisnite **Poveži** in dovolite dostop.

Odjemalčevega ID-ja ni treba vpisovati v kodo – Google ga prepozna po imenu paketa in SHA-1.

## Dovoljenja

- `MANAGE_EXTERNAL_STORAGE` (Android 11+) – dostop do vseh datotek (aplikacija ob zagonu vpraša)
- `READ/WRITE_EXTERNAL_STORAGE` – starejše različice Androida
- `INTERNET` – Drive, FTP, SFTP
- `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` – namestitev APK datotek in lastnih posodobitev
- `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_DATA_SYNC` – opravila v ozadju in obvestila o posodobitvah

## Zgradba kode

```
fs/        FileSource vmesnik in viri: LocalSource, DriveSource, FtpSource, SftpSource, CategorySource
           TaskManager (kopiranje/premikanje med viri), TrashManager, ArchiveUtil, BulkRename, Cleaner, DriveAuth
doc/       bralnik in orodja PDF, predogled dokumentov Office
work/      storitev za opravila v ozadju, preverjanje in namestitev posodobitev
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

- Ob vsakem pushu na `main` GitHub Actions požene teste, zgradi APK (različica `2.1.N`, kjer je N zaporedna
  številka gradnje + 100) in ga objavi kot izdajo `build-N`. Opis izdaje je zadnji razdelek v `CHANGELOG.md`.
- Aplikacija izdaje preverja ob zagonu in dvakrat na dan v ozadju. APK prenese, preveri kontrolno vsoto,
  ime paketa in različico ter ga namesti, ko aplikacije ne uporabljate in ne teče nobeno opravilo.
- Za namestitev brez potrjevanja sta potrebna Android 12+ in dovoljenje »Nameščanje neznanih aplikacij«;
  prvo posodobitev lahko sistem kljub temu da v potrditev. Na starejših različicah namestitev vedno potrdite sami.
- Način (samodejno / samo obvesti / izklopljeno) in omejitev na Wi-Fi sta v Nastavitvah.
- Vsi APK-ji so podpisani z istim ključem (`app/debug.keystore`), zato se nova različica namesti čez staro.
- **Repozitorij mora biti javen** (ali izdaje objavljene v javnem repozitoriju), sicer aplikacija brez
  prijave do izdaj ne more dostopati. Repozitorij za posodobitve je nastavljen v `app/build.gradle.kts`
  (`UPDATE_REPO`).
