<div align="center">

<img src="docs/images/icon.png" width="112" alt="GitMax-Symbol: ein beerenfarbener Kieselstein mit Commit-Knoten">

# GitMax

**Ein persönlicher Git-Client für Android.**<br>
GitHub und GitLab verknüpfen, viele Repos in einen Ordner klonen und aktualisieren, Änderungen ansehen, committen und pushen, alles am Handy.

[![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)](#installieren)
[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](#bauen-und-testen)
[![JGit 7.8](https://img.shields.io/badge/Engine-JGit%207.8-F05032?logo=git&logoColor=white)](https://www.eclipse.org/jgit/)
[![CI](https://github.com/lembergmax/GitMax/actions/workflows/ci.yml/badge.svg)](https://github.com/lembergmax/GitMax/actions/workflows/ci.yml)
[![Lizenz: MIT](https://img.shields.io/badge/Lizenz-MIT-blue)](LICENSE)

[English](README.md) · **Deutsch**

<img src="docs/images/hero.png" alt="GitMax auf dem Handy: die lokale Repo-Liste mit Status-Kieseln, ein Repo mit Änderungen und der Commit-Verlauf">

</div>

---

## Inhalt

- [Warum GitMax](#warum-gitmax)
- [Screenshots](#screenshots)
- [Funktionen](#funktionen)
- [Installieren](#installieren)
- [Erste Schritte](#erste-schritte)
- [So funktioniert es](#so-funktioniert-es)
- [Sicherheit und Datenschutz](#sicherheit-und-datenschutz)
- [Grenzen](#grenzen)
- [Bauen und testen](#bauen-und-testen)
- [Projektaufbau](#projektaufbau)
- [Technik](#technik)
- [Mitwirken](#mitwirken)
- [Lizenz](#lizenz)

## Warum GitMax

Die meisten Git-Apps für Android verstecken deine Repos im privaten App-Speicher oder machen aus dem Klonen von zehn Repos zehn Handgriffe. GitMax ist um die vier Dinge gebaut, die du unterwegs wirklich tust (**Klonen, Update, Commit, Push**); alles andere liegt eine Ebene tiefer.

- 📁 **Ein Ordner, alle Repos.** Repos liegen als normale Ordner in einem öffentlichen Verzeichnis (standardmäßig `/GitMax`), damit Dateimanager, Editoren und Termux sie auch sehen.
- 📦 **Alles gebündelt.** Wähle in „Entdecken“ ein Dutzend Repos und klone sie in einem Zug; mit **Alle aktualisieren** ziehen alle Repos nach. Ein Konflikt in einem Repo hält die anderen nie auf.
- 🪨 **Status auf einen Blick.** Jedes Repo ist ein Kieselstein, dessen Ring den Zustand zeigt (sauber, geändert, voraus, zurück, auseinandergelaufen, Konflikt) und beim Klonen oder Aktualisieren zugleich die Fortschrittsanzeige ist.
- 🔐 **Token oder SSH.** Personal Access Tokens je Konto oder SSH-Schlüssel, die auf dem Gerät erzeugt und gespeichert werden. Geheimnisse verlassen den Android Keystore nie.
- 🌗 **Fürs Handy gemacht.** Material 3, Hell und Dunkel, dynamische Farben als Option, Tablet-Layout, geeignet für große Schrift, Englisch und Deutsch.

## Screenshots

> Alle Screenshots zeigen erfundene Demo-Repositories und einen lokalen Testserver, kein echtes Konto.

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/images/screens/de_01_local.png" alt="Lokal: alle Repos mit Status-Kieseln"><br><sub><b>Lokal</b><br>jedes Repo und sein Zustand</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/de_02_discover.png" alt="Entdecken: die Repos deiner Konten"><br><sub><b>Entdecken</b><br>Repos aller verknüpften Konten</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/04_clone_sheet.png" alt="Klon-Sheet mit Zielordner und Optionen"><br><sub><b>Klonen</b><br>eins oder viele, in einen Ordner</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/05_activity.png" alt="Aktivität: Ergebnisse der letzten Vorgänge"><br><sub><b>Aktivität</b><br>Fortschritt, Ergebnis, Wiederholen</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/screens/de_06_repo_detail.png" alt="Repo-Detail mit geänderten und neuen Dateien"><br><sub><b>Repo</b><br>Aktualisieren · Committen · Pushen</sub></td>
    <td align="center"><img src="docs/images/screens/07_commit_sheet.png" alt="Commit-Sheet mit Nachricht und Optionen"><br><sub><b>Commit</b><br>vormerken, ändern, committen und pushen</sub></td>
    <td align="center"><img src="docs/images/screens/12_history.png" alt="Commit-Verlauf"><br><sub><b>Verlauf</b><br>filtern nach Autor, Pfad, Text</sub></td>
    <td align="center"><img src="docs/images/screens/14_diff.png" alt="Diff einer Datei"><br><sub><b>Diff</b><br>untereinander oder nebeneinander</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/screens/09_viewer.png" alt="Dateiansicht mit Syntaxfärbung"><br><sub><b>Viewer</b><br>Syntaxfärbung, Suche</sub></td>
    <td align="center"><img src="docs/images/screens/10_editor.png" alt="Einfacher Editor"><br><sub><b>Editor</b><br>Speichern und Committen in einem Schritt</sub></td>
    <td align="center"><img src="docs/images/screens/16_conflicts.png" alt="Konfliktlösung"><br><sub><b>Konflikte</b><br>meine, andere, beide oder von Hand</sub></td>
    <td align="center"><img src="docs/images/screens/de_17_settings.png" alt="Einstellungen"><br><sub><b>Einstellungen</b><br>Design, Sprache, nur im WLAN</sub></td>
  </tr>
</table>

<div align="center">
<img src="docs/images/light-dark.png" alt="Helles und dunkles Design nebeneinander">
</div>

<details>
<summary><b>Mehr: Tablet-Layout</b></summary>
<br>
<p align="center">
  <img src="docs/images/screens/30_tablet_local.png" width="560" alt="Tablet-Layout mit Navigationsleiste an der Seite">
</p>
</details>

> Die Bildschirme mit englischem Text (Klon-Sheet, Aktivität, Commit, Verlauf, Diff, Viewer, Editor, Konflikte) zeigen dieselbe App in der englischen Oberfläche.

## Funktionen

**Die vier Standardhandlungen sind nie mehr als zwei Tipper entfernt**

| Aktion | Was sie tut |
|---|---|
| **Klonen** | Ein oder mehrere Repos aus *Entdecken* in einen Zielordner (`Ordner/Repo`, bei Namenskollision `Ordner/Repo-besitzer`). Auch per Adresse oder über *Teilen* aus einer anderen App. Läuft in einem Vordergrunddienst weiter, wenn die App im Hintergrund ist. Flach klonen, Submodule und SSH sind Optionen. Ein unterbrochener Klon bleibt liegen und lässt sich fortsetzen, auch nach dem Schließen der App. |
| **Update** | `fetch --prune`, dann Fast-Forward, Merge oder Rebase (je Repo einstellbar). Stehen lokale Änderungen im Weg: *Zwischenspeichern und aktualisieren* oder Abbruch. *Alle aktualisieren* mit einem Tipp. Konflikte laufen nie still durch und halten einen Sammel-Update nie an. |
| **Commit** | Dateien einzeln, im Diff auch einzelne Abschnitte oder Zeilen vormerken oder alles mitnehmen, Commit-Identität pro Repo oder Konto, Amend. *Committen und pushen* in einem Schritt. |
| **Sync** | Ein Knopf: alles committen (die Nachricht siehst und änderst du vorher), aktualisieren, pushen. Auch aus dem Widget auf dem Startbildschirm, das die Repos mit Arbeit zeigt. |
| **Push** | Aktueller Branch zum Upstream. Ist der Remote inzwischen weiter, heißt es „Erst aktualisieren“, nie ein stiller Force-Push. *Push erzwingen* (Repo-Menü, nach Eintippen des Repo-Namens) gibt es für geänderten oder neu aufgesetzten Verlauf; er überschreibt nur, wenn der Remote noch dem Stand entspricht, den du selbst zuletzt abgerufen hast. |

**Erweitert** (Repo-Menü › Erweitert)

Verlauf mit Filtern und Diff · Branches (wechseln, anlegen, umbenennen, löschen, zusammenführen, aufsetzen) · Stash · Tags · Remotes (auch zwischen https und ssh umstellen) · Konfliktlösung (meine Fassung, die andere, beide oder von Hand; fortsetzen, überspringen, abbrechen) · Reset, Revert, Cherry-pick · Submodule · `.gitignore` und persönliche Ausschlüsse · nicht verfolgte Dateien entfernen · Git-Daten verdichten · Blame · neues Repo (lokal und beim Anbieter anlegen, erster Push) · SSH-Schlüssel und bekannte Server · Repo vom Gerät löschen.

**Abkürzungen:** Branch wechseln per Tipp auf den Branch im Repo-Kopf · alle Änderungen verwerfen, mit Rückgängig · mehrere Dateien auswählen · eine neue Datei *ignorieren* · das Repo im Browser öffnen oder den Link kopieren · *Alle aktualisieren*, *Entdecken* und *Aktivität* auf dem App-Symbol. *Frühere Stände* (Erweitert) nimmt Reset, Rebase oder Amend zurück.

**Pull-Requests und Issues:** im Repo-Menü für dieses Repo, oder unter *Entdecken* für die offenen Requests all deiner Konten. Branches, Prüfergebnis, Beschreibung und Gespräch. Du kannst für deinen Branch einen Request anlegen, kommentieren und ihn mergen (Merge-Commit, Squash oder Rebase; der Branch auf dem Server lässt sich löschen). Anlegen, Kommentieren und Mergen brauchen Schreibrechte im Token. Bei geklonten Repos lässt sich der Branch eines Requests auschecken (aus einem Fork nur als losgelöster Commit).

**CI-Läufe:** Repo-Menü › *Workflow-Läufe* (GitHub) oder *Pipelines* (GitLab), auch aus einem Request: die letzten 30 Läufe, ihre Jobs und das Protokoll je Job als reiner Text, und *Fehlgeschlagene Jobs neu starten*. Eine Meldung bei roten Läufen lässt sich je Repo einschalten (standardmäßig aus); geprüft wird zusammen mit dem Abruf im Hintergrund.

**Releases und Downloads:** Repo-Menü › *Releases*, oder unter *Entdecken* für jedes Repo (öffentliche Repos auf github.com und gitlab.com auch per Adresse, ohne Konto). Notizen und Dateien eines Releases; eine Datei landet unter *Downloads*, GitMax installiert sie nie, und eine Prüfsumme von GitHub wird geprüft.

**Signierte Commits** (Einstellungen, standardmäßig aus): Jeder Commit aus GitMax wird mit einem deiner SSH-Schlüssel signiert. GitHub und GitLab zeigen ihn als geprüft, sobald der öffentliche Schlüssel dort als *Signier*-Schlüssel eingetragen ist.

**Git LFS:** Dateien aus LFS kommen als kleine Zeigerdateien an. Die Repo-Seite nennt, wie viele fehlen und wie groß sie sind, und *Laden* holt sie, mit Fortschritt, Abbrechen und Fortsetzen. Geänderte LFS-Dateien werden als Zeiger committet, ihr Inhalt geht beim nächsten Push zum Server. GitMax behält eine Kopie unter `.git/lfs`, deshalb holen Verwerfen und Branch-Wechsel eine geladene Datei ohne neuen Download zurück.

**Abruf im Hintergrund** (Einstellungen, standardmäßig aus): stündlich, alle sechs Stunden oder täglich, nur in ungemessenen Netzen, sofern du mobile Daten nicht erlaubst. Eine Benachrichtigung nennt die Repos mit neuen Commits; zusammengeführt wird nichts. Einzelne Repos lassen sich ausnehmen.

**Einstellungen sichern:** *Exportieren* und *Importieren* in den Einstellungen, ohne Token und SSH-Schlüssel. Außerdem hält GitMax `Documents/gitmax-settings.json` von selbst aktuell (abschaltbar) und bietet nach einer Neuinstallation an, sie einzulesen. Konten kommen mit, ihren Token gibst du neu ein; SSH-Schlüssel, bekannte Server, das Signieren und der Verlauf sind nicht dabei.

**Dateien:** Dateibaum mit Git-Markierungen, Viewer und einfacher Editor (Zeilennummern, Suchen und Ersetzen, Syntaxfärbung, Zeilenenden und BOM bleiben erhalten, Speichern atomar) und *Speichern und committen*. Markdown-Dateien öffnen als Vorschau (Bilder werden nicht geladen, HTML wird nicht ausgeführt), *In Dateien suchen* findet Text im ganzen Repo, und *Verlauf dieser Datei* zeigt die Commits, die sie geändert haben.

**Einstellungen:** Arbeitsordner, Konten, SSH-Schlüssel, Design (System, Hell, Dunkel), Systemfarben, Sprache (System, English, Deutsch), *Nur im WLAN* für Übertragungen, Abruf im Hintergrund, *App-Sperre* (Fingerabdruck oder Geräte-PIN, fragt standardmäßig nach 5 Minuten erneut), *Commits signieren* und der Signierschlüssel, Updates, Export und Import all dessen, Lizenzen. Ist die App abgestürzt, zeigt *Letzter Absturz* den Bericht.

## Installieren

Lade die APK unter [Releases](https://github.com/lembergmax/GitMax/releases) herunter und öffne sie auf dem Handy („Installation aus unbekannten Quellen“ muss für die App erlaubt sein, mit der du sie öffnest). Danach aktualisiert sich GitMax selbst: Beim Start sucht es höchstens einmal am Tag nach einem neuen Release (abschaltbar), außerdem mit *Nach Updates suchen* in den Einstellungen. Es lädt die APK von GitHub, prüft Größe, Prüfsumme, Version und Signatur, und Android fragt vor der Installation nach.

Ein selbst gebauter Stand ist mit einem anderen Schlüssel signiert und aktualisiert sich nicht. Zum Wechsel auf die veröffentlichte APK deinstalliere ihn einmal (deine Repos bleiben in ihren Ordnern; Konten, Schlüssel und Einstellungen richtest du neu ein).

Selbst bauen:

```bash
git clone https://github.com/lembergmax/GitMax.git
cd GitMax
./gradlew assembleDebug          # build/outputs/apk/debug/GitMax-debug.apk
adb install -r build/outputs/apk/debug/GitMax-debug.apk
```

Voraussetzungen: JDK 21 und das Android SDK (Plattform 36, Build-Tools 36.1.0); der SDK-Pfad steht in `local.properties` (`sdk.dir=…`). Unter Windows `gradlew.bat`. Ein signierter Release-Build braucht einen eigenen Keystore, siehe [Bauen und testen](#bauen-und-testen).

> **Stand:** GitMax 0.9.0 ist eine frühe Fassung. Sie wurde auf einem Android-15-Emulator gegen lokale Testserver (HTTP und SSH) entwickelt und geprüft. Echte GitHub- und GitLab-Konten und echte Geräte werden noch getestet; rechne mit Ecken und Kanten und melde, was dir auffällt.

## Erste Schritte

1. **Arbeitsordner wählen.** Beim ersten Start bietet *Lokal* an, den Ordner `GitMax` im Telefonspeicher anzulegen, und führt zur Freigabe **Zugriff auf alle Dateien**. Repos liegen dort als echte Ordner, damit andere Apps sie sehen. Ohne die Freigabe kann GitMax sie nicht lesen und sagt das mit einem Knopf zur Systemeinstellung.
2. **Konto verbinden** (Einstellungen › Konten). *Token erstellen* öffnet die Token-Seite des Anbieters mit vorgeschlagenen Rechten (GitHub klassisch: `repo`, `workflow`; GitLab: `api`, `read_repository`, `write_repository`); füge den Token ein. Selbst gehostetes GitLab und GitHub Enterprise gehen mit eigener Adresse.
3. **Klonen.** Öffne *Entdecken*, halte ein Repo gedrückt, um die Auswahl zu beginnen, wähle weitere, tippe auf *Klonen*.
4. **Arbeiten.** Ändere Dateien mit einer beliebigen App oder dem eingebauten Editor, öffne dann das Repo, *Committen*, *Pushen*.
5. **Optional: SSH.** Einstellungen › SSH-Schlüssel: Ed25519- (oder RSA-4096-)Schlüssel erzeugen oder importieren, den öffentlichen Schlüssel beim Anbieter hinterlegen und *Über SSH klonen* wählen. Beim ersten Kontakt mit einem Server zeigt GitMax dessen Fingerabdruck; ein geänderter Server-Schlüssel ist ein harter Fehler. Die Fingerabdrücke von github.com und gitlab.com sind vorbekannt.

Die Oberfläche folgt deiner Systemsprache (Englisch oder Deutsch). Nur für GitMax ändern: Einstellungen › Sprache oder die App-Sprache in den Android-Einstellungen.

## So funktioniert es

```mermaid
flowchart TD
    UI["UI · eine Activity, Fragmente, ViewModels"] --> OPS["Vorgänge · Warteschlange, Vordergrunddienst, Verlauf"]
    UI --> REPO["Repositories · Konten, Remote-Repos, lokale Repos"]
    OPS --> GIT["git · JGit-Engine, SSH, Fehlerabbildung"]
    REPO --> PROVIDER["provider · GitHub und GitLab REST"]
    REPO --> STORAGE["storage · Geheimnis-Tresor, Arbeitsordner, Scanner, Dateien"]
    GIT --> STORAGE
    GIT --> DOMAIN["domain · reine Java-Regeln und Records"]
    PROVIDER --> DOMAIN
    STORAGE --> DOMAIN
```

- **Engine:** [JGit](https://www.eclipse.org/jgit/) 7.8 mit Apache MINA SSHD; es wird kein `git`-Programm mitgeliefert oder gebraucht. Alles läuft hinter einer kleinen `GitEngine`-Schnittstelle und ist gegen lokale Bare-Repos, eine Fake-Anbieter-API und einen echten Apache-MINA-SSH-Testserver getestet; HTTP-Übertragungen wurden zusätzlich Ende-zu-Ende gegen `git http-backend` geprüft.
- **Vorgänge:** ein Klon zugleich, zwei andere Vorgänge parallel, höchstens einer je Repo-Ordner. Sie laufen in einem `dataSync`-Vordergrunddienst mit Fortschritts-Benachrichtigung und Abbrechen-Aktion, mit einem Wakelock nur, solange gearbeitet wird.
- **Eigenheiten des Telefonspeichers** nimmt GitMax dir ab: keine Symlinks, keine Hardlinks, keine Dateinamen mit `: ? * " < > | \`. Klone werden mit `core.symlinks=false` und `core.fileMode=false` ausgecheckt, ein halber Klon wird aufgeräumt (auch nach einem Absturz), außer er lässt sich fortsetzen (nächster Punkt), und ein Repo mit verbotenen Dateinamen wird gemeldet, statt Unordnung zu hinterlassen.
- **Große Repos** werden in Teilschritten geklont. GitMax holt zuerst den Verlauf und die Dateiliste, dann die Dateiinhalte in Paketen von etwa 200 MiB. Jedes fertige Paket bleibt liegen, und nach einem Verbindungsabbruch wird nur das gerade laufende Paket wiederholt. Ohne Netz wartet der Klon bis zu 30 Minuten und läuft danach von selbst weiter. Hält er trotzdem an (App geschlossen, lange Funkpause), bleibt der Ordner in *Lokal* als „Klon unvollständig“ stehen, *Aktivität* bietet *Fortsetzen* an, und alles schon Geladene wird weiterverwendet. Der Fortschritt zeigt, wie viele Daten angekommen sind. Einzelne Objekte über 2 GiB gehen ebenfalls: Das reguläre JGit lehnt sie ab, deshalb ändert der Build diese Prüfung. Ein Server, der diese schrittweisen Anfragen verweigert, bekommt einen normalen Klon in einem Zug; der lässt sich nicht fortsetzen.
- **Zustand ist ausdrücklich:** ViewModels halten ihren Zustand nur auf dem Hauptthread; Hintergrundarbeit meldet mit vollständigen Momentaufnahmen zurück, nie mit Änderungen.

## Sicherheit und Datenschutz

- Token und SSH-Schlüssel liegen **ausschließlich** im `SecretVault`, verschlüsselt mit einem Android-Keystore-Schlüssel (AES-256-GCM, der Name des Geheimnisses ist als zusätzlich authentifizierte Daten gebunden). Sie stehen nie in Logs, Remote-URLs, `.git/config`, Backups oder Fehlermeldungen; Remote-Adressen werden von Zugangsdaten bereinigt.
- Zugangsdaten gehen nur an den Host des Kontos, zu dem sie gehören; eine Weiterleitung auf einen fremden Host bekommt deinen Token nie. HTTP-Weiterleitungen werden nur für `GET` und nur auf demselben Host verfolgt.
- Die automatische Sicherung der Einstellungen ist eine Textdatei ohne Geheimnisse in `Documents`. Darin stehen Serveradressen, Kontonamen und Commit-E-Mails, und andere Apps mit Dateizugriff können sie lesen; abschaltbar. Ein Import schaltet die App-Sperre nie aus und übernimmt keine Server-Schlüssel.
- Cloud-Sicherung und Geräte-Übertragung sind ganz abgeschaltet (`allowBackup=false`, leere Extraktionsregeln). Die Eingabe einer SSH-Passphrase sperrt Bildschirmfotos.
- Keine Analyse, keine Werbung. Stürzt GitMax ab, behält es einen Bericht auf dem Handy (Token und Schlüssel geschwärzt, soweit erkannt); er wird nie gesendet und verlässt die App nur, wenn du ihn kopierst. Netzwerkverkehr geht nur zu deinen Git-Servern, den Schnittstellen der Anbieter und, bei der Update-Suche einer veröffentlichten Version, zu GitHub (`api.github.com` und dessen Download-Server, ohne Konto und ohne Daten von dir; abschaltbar).
- **HTTPS ist Standard und Regel.** Unverschlüsseltes `http://` gibt es nur für einen selbst gehosteten Server, der kein HTTPS anbietet: Du gibst ihn beim Verbinden als `http://adresse` ein, GitMax lässt dich die unverschlüsselte Verbindung bestätigen, und das Konto zeigt eine Warnung. Für github.com und gitlab.com geht es nie, und dein Token wird nie über HTTP an einen Server geschickt, den du nicht so verbunden hast.
- Mit eingeschalteter *App-Sperre* zeigen die App und die Übersicht der letzten Apps vor dem Entsperren nichts, und das Widget nennt kein Repo.
- Zerstörerische Aktionen fragen vorher und sagen, was verloren geht; die unumkehrbaren (Push erzwingen, vom Gerät löschen) verlangen das Eintippen des Repo-Namens.
- *Nur im WLAN* (Einstellungen) hält Übertragungen bei mobilen Daten an, bis du *Trotzdem versuchen* wählst.

## Grenzen

- **Git LFS:** Geladen wird nur auf Knopfdruck und nur über HTTP(S) (ein SSH-Remote nutzt das Konto desselben Servers). Die Dateien belegen auf dem Handy den doppelten Platz, eine `.lfsconfig` im Repo wird ignoriert, und Dateisperren gibt es nicht.
- Keine Git-Hooks (JGit führt keine aus), keine GPG-Signierung (Commits lassen sich mit SSH-Schlüsseln signieren), Signaturen fremder Commits werden angezeigt, aber nicht geprüft, kein Partial Clone, kein interaktives Rebase.
- Der Telefonspeicher verbietet Symlinks, Hardlinks und einige Zeichen in Dateinamen; ein Repo mit solchen Dateien lässt sich nicht klonen.
- Dateien über 2 MiB öffnet der Viewer nur auf Nachfrage und langsam; der Editor bearbeitet bis etwa 1 MiB.
- Lange Klone sind durch Telefon und Netz begrenzt; „flach“ (nur der letzte Stand) spart Zeit und Platz. Eine einzelne riesige Datei kommt in einer einzigen HTTP-Antwort, und Git kann nicht mitten in einem Objekt fortsetzen: Reißt die Verbindung, während diese Datei unterwegs ist, beginnt sie von vorn. Kappt ein Proxy vor deinem Server lange Antworten, erhöhe seine Zeitlimits oder klone über SSH.
- GitMax braucht die Freigabe **Zugriff auf alle Dateien**, um Repos in einem öffentlichen Ordner abzulegen. Einen Ausweichordner im privaten App-Speicher gibt es nicht.

## Bauen und testen

JDK 21 und das Android SDK sind nötig (`sdk.dir` in `local.properties`). Das Plugin liegt auf dem Wurzelprojekt, die Aufgaben sind unpräfixiert:

```bash
./gradlew assembleDebug                 # Debug-APK
./gradlew testDebugUnitTest             # JVM-Tests: JGit gegen lokale Bare-Repos, eine Fake-Anbieter-API, ein SSH-Testserver
./gradlew lintDebug                     # Lint; Fehler brechen ab
./gradlew connectedDebugAndroidTest     # Gerätetests auf Emulator oder Gerät (echter Telefonspeicher)
./gradlew assembleRelease               # R8-geschrumpfte Release-APK (ohne Keystore unsigniert)
```

Führe die Gerätetests auch gegen das geschrumpfte und obfuskierte Paket aus (JGit und SSHD nutzen Reflection und `ServiceLoader`, was R8 brechen kann; die Keep-Regeln stehen in `proguard-rules.pro`):

```bash
./gradlew -PtestBuildType=minified connectedMinifiedAndroidTest
```

> Hängt ein echtes Handy am Rechner, läuft `connected…AndroidTest` auf **jedem** angeschlossenen Gerät und deinstalliert die App danach. Wähle mit `ANDROID_SERIAL` eines aus.

**Signierter Release.** Die Signierangaben stehen in `local.properties` (oder als Umgebungsvariablen) und nicht im Repo:

```properties
RELEASE_STORE_FILE=C\:\\Pfad\\zu\\deinem-release.jks
RELEASE_STORE_PASSWORD=…
RELEASE_KEY_ALIAS=dein-alias
RELEASE_KEY_PASSWORD=…
```

Bewahre den Keystore sicher auf: Jedes Update muss mit demselben Schlüssel signiert sein, und die verschlüsselten Konten hängen an der Installation (nach einer Neuinstallation musst du sie neu verknüpfen).

## Projektaufbau

```
src/main/java/de/lembergmax/gitmax/
├── domain/      reine Regeln ohne Android: Records, Namen, Klon-Planung, Lizenz- und LFS-Erkennung, Syntaxfärbung
├── provider/    GitHub- und GitLab-API (HttpURLConnection, Paginierung, Fehlerabbildung)
├── git/         JGit-Engine, Fehlerabbildung, Verlauf/Branches/Stash/Konflikte/Blame, SSH (git/ssh)
├── storage/     Geheimnis-Tresor, Konten, Arbeitsordner, Repo-Scanner, Dateizugriff, Einstellungen
├── ops/         Vorgangs-Warteschlange, Verlauf, Vordergrunddienst, Benachrichtigungen, Netz-Regel
├── repository/  Konten, Remote-Repos und lokale Repos im Zusammenspiel
└── ui/          eine Activity, Fragmente, ViewModels
```

Die Schichten zeigen strikt nach unten: UI → ViewModel → Repository/Ops → git | provider | storage → domain.

> Quellcode-Kommentare sind deutsch; Bezeichner und alle Oberflächentexte sind englisch mit deutscher Übersetzung (`values/` und `values-de/`).

## Technik

Java 21 · Android Gradle Plugin 8.13 · Material 3 mit XML-Views (kein Kotlin, kein Compose) · eine Activity mit der Navigation-Komponente · JGit 7.8 und Apache MINA SSHD · EdDSA-Java für Ed25519 · SLF4J · minSdk 34, targetSdk 36 · Schriften Figtree und Commit Mono · Symbole aus Material Symbols.

## Mitwirken

Issues und Pull Requests sind willkommen. Änderungen kommen nur über einen Pull Request auf `main`, und vorher muss der CI-Lauf (Unit-Tests, Lint, Debug- und Release-Build) grün sein. Bitte halte `domain/` frei von Android-Importen, ergänze Tests für Änderungen an Engine und Domäne und trage jeden neuen Oberflächentext sowohl in `values/strings.xml` als auch in `values-de/strings.xml` ein.

## Lizenz

[MIT](LICENSE) © 2026 Max Lemberg.

GitMax baut auf freier Software auf: JGit (Eclipse Distribution License 1.0), Apache MINA SSHD, JavaEWAH und AndroidX / Material Components (Apache 2.0), EdDSA-Java (CC0), SLF4J (MIT), die Schriften Figtree und Commit Mono (SIL OFL 1.1) und Material Symbols (Apache 2.0). Die Texte stehen in der App unter Einstellungen › Über GitMax.
