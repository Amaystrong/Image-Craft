# MediaDisplay (ImageCraft)

Mod do Minecrafta **Forge 1.20.1**: zdjęcia (PNG, JPG) i animowane GIF-y w świecie, wspólna biblioteka serwera,
edytor transformacji i trwały lokalny cache. Specyfikacja: *MediaDisplay – Specyfikacja v1.4*.

## Budowanie

Wymaga JDK 17.

```
./gradlew build
```

Gotowy plik: `build/libs/mediadisplay-<wersja>.jar`. Każdy push buduje jar w GitHub Actions
(zakładka *Actions* → ostatni przebieg → artefakt `mediadisplay-jar`).

## Stan prac

| Etap | Zakres | Stan |
|---|---|---|
| 1. Fundament | Media Item, mocowanie, model danych, pakiety, zapis | gotowe |
| 2. Multimedia | Import, biblioteka plików, cache, transfery, tekstury | gotowe |
| 3. Interakcje | Podgląd stawiania, obrysy, odporność, brak efektów | gotowe |
| 4. Transformacje | Skala, przesunięcie, obrót, pivot, alfa, strony, culling | gotowe |
| 5. GUI | Centralny edytor, DragNumberField, zakładki, historia | gotowe |
| 6. Multiplayer | Blokady, autozapis, synchronizacja | blokady i autozapis gotowe |
| 7. Biblioteka | Kopiowanie, tooltip, import OP, zaznaczanie, usuwanie | – |
| 8. GIF i testy | Synchronizacja czasu, optymalizacja, testy łącza | – |

## Stawianie

PPM z Media Item: na ścianie obraz przylega do ściany. Na podłodze leży płasko (góra obrazu od stawiającego), gdy
patrzysz wyraźnie w dół (co najmniej 40°); pod mniejszym kątem stoi pionowo. Na suficie analogicznie: patrząc w górę
co najmniej 40° – płasko (czytelny z miejsca stawiania), inaczej wisi pionowo. W powietrzu stoi pionowo przodem do
gracza. CTRL+MMB kopiuje obraz z konfiguracją do ekwipunku.

## Edytor

PPM z Media Item na obrazie otwiera edytor (serwer przyznaje blokadę jednemu graczowi na obraz; inni widzą
pomarańczowy obrys z kłódką). Podgląd 3D po lewej (LPM – obrót kamery, kółko – przybliżenie, MMB – reset widoku),
zakładki po prawej. Pola liczbowe: przeciąganie LPM w lewo/prawo (ALT 0,1×, SHIFT 10×), strzałki ‹ ›, dwuklik –
wpis, MMB – reset, ESC w trakcie przeciągania – anulowanie. CTRL+Z / CTRL+SHIFT+Z – 10 operacji, historia znika po
zamknięciu. CTRL+V – link, plik albo obraz ze schowka (tylko OP). Autozapis do 20 razy na sekundę.

## Komendy

- `/mediadisplay import <url>` – OP: import obrazu z bezpośredniego linku do biblioteki serwera
- `/mdupload <ścieżka>` – OP: przesłanie pliku z dysku (komenda klienta)
- `/mediadisplay list` – ostatnie materiały w bibliotece
- `/mediadisplay give <nazwa|id>` – Media Item z wybranym materiałem

## Pliki

- Serwer: `world/mediadisplay/` (`files/`, `thumbnails/`, `library.json`), limity w `world/serverconfig/mediadisplay-server.toml`
- Klient: `mediadisplay/cache/` w folderze instancji, ustawienia w `config/mediadisplay-client.toml`
