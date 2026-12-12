# AllMobDrops – Anleitung

Ein Paper-Plugin für die Challenge „Alle Mob-Drops": Du bekommst immer einen Mob vorgegeben und musst alle seine Drops sammeln (auch Handitems, keine Rüstung). Sind alle da, kommt der nächste Mob dran. Auf frühere Items darfst du jederzeit zurückgreifen.

## Was das Plugin macht

- Zeigt oben eine Boss-Bar mit dem aktuellen Mob und dem Fortschritt.
- Zählt einen Drop, sobald er beim Tod des aktuellen Mobs herunterfällt.
- Entfernt die Drops von Mobs, die noch nicht dran sind (abschaltbar).
- Sperrt andere Item-Quellen: Kisten-Loot, Handel mit Dorfbewohnern, Angeln, Piglin-Tauschhandel.
- Abbauen und Craften bleiben erlaubt (in `config.yml` änderbar).
- Speichert den Fortschritt in `plugins/AllMobDrops/data.yml`.

## Schritt 1: Die Plugin-Datei (.jar) bauen

### Weg A: ohne Installation, mit GitHub (empfohlen)

1. Auf github.com ein kostenloses Konto anlegen und ein neues Repository erstellen (z. B. `AllMobDrops`).
2. Alle Dateien aus diesem Ordner hochladen („Add file" → „Upload files"). Wichtig: Auch der Ordner `.github/workflows` mit `build.yml` muss dabei sein. Falls der versteckte Ordner beim Hochladen fehlt: „Add file" → „Create new file", als Namen `.github/workflows/build.yml` eintippen und den Inhalt der Datei einfügen.
3. Oben auf den Reiter **Actions** gehen. Der Build „Build" läuft automatisch (ca. 1–2 Minuten).
4. Den fertigen Lauf anklicken und unten unter **Artifacts** `AllMobDrops` herunterladen. In der ZIP liegt `AllMobDrops.jar`.

### Weg B: auf dem eigenen PC

1. Java 21 (JDK) und Maven installieren.
2. Im Projektordner `mvn package` ausführen.
3. Die Datei liegt danach in `target/AllMobDrops.jar`.

## Schritt 2: Server einrichten

1. Von papermc.io/downloads/paper den Paper-Server in deiner Minecraft-Version herunterladen.
2. Ordner anlegen, Paper-Jar hineinlegen und starten: `java -jar paper-*.jar nogui`.
3. Beim ersten Start in `eula.txt` `eula=true` setzen und erneut starten.
4. Server stoppen (`stop`).

Hast du einen gemieteten Server (z. B. Aternos, Nitrado …): Software „Paper" wählen und die Datei über den Datei-Upload deines Anbieters in den Ordner `plugins` laden.

## Schritt 3: Plugin installieren

1. `AllMobDrops.jar` in den Ordner `plugins` des Servers legen.
2. Server starten. Im Log steht dann „Stufen geladen".
3. Dich selbst zum Operator machen: in der Server-Konsole `op DeinName`.
4. Im Spiel `/amd start` eingeben. Fertig.

## Befehle

| Befehl | Wirkung |
| --- | --- |
| `/amd status` | Aktueller Mob und was noch fehlt (für alle) |
| `/amd list` | Alle Mobs in Reihenfolge (für alle) |
| `/amd start` | Challenge starten / fortsetzen |
| `/amd stop` | Pausieren (Regeln sind dann aus) |
| `/amd skip` | Aktuelle Stufe überspringen (zum Korrigieren) |
| `/amd reset confirm` | Gesamten Fortschritt löschen |
| `/amd reload` | `stages.yml` und `config.yml` neu laden |

## Anpassen

### Mob-Liste ändern (`plugins/AllMobDrops/stages.yml`)

```yaml
stages:
  - mob: cow
    drops: [LEATHER, BEEF]
  - mob: drowned
    drops: [ROTTEN_FLESH, "COPPER_INGOT|GOLD_INGOT", TRIDENT]
```

- Die Reihenfolge in der Datei ist die Reihenfolge der Challenge.
- `"A|B"` (in Anführungszeichen) heißt: Eine der beiden Varianten reicht.
- Item-Namen sind die englischen Minecraft-Namen in Großbuchstaben mit Unterstrichen.
- Danach `/amd reload`.
- Unbekannte Mobs oder Items überspringt das Plugin und schreibt eine Warnung ins Server-Log.

### Regeln ändern (`plugins/AllMobDrops/config.yml`)

Jede Regel lässt sich mit `true`/`false` an- oder ausschalten, zum Beispiel `block-mining-drops: true`, wenn auch abgebaute Blöcke nichts droppen sollen.

## Wichtig zu wissen

- Die Drop-Listen sind aus meinem Wissen zusammengestellt und noch nicht im Spiel getestet. Fällt ein Item bei einem Mob nie, mit `/amd skip` überspringen oder das Item in `stages.yml` löschen.
- Nicht in der Standardliste, aber ergänzbar: Köpfe durch aufgeladene Creeper, Schallplatten bei Skelett-/Creeper-Kills, gebratenes Fleisch bei brennenden Mobs.
- Ein Drop zählt, sobald er beim Tod fällt. Man muss ihn nicht aufheben.
- Nicht gesperrt (Ehrensache): Archäologie, Tresore der Prüfungskammern, Raid-Belohnungen, Geschenke von Katzen und Dorfbewohnern, Creative-Modus, `/give`.
- Läuft das Plugin nicht auf deiner Paper-Version, schick mir die Fehlermeldung aus dem Server-Log.
