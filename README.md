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
| 6. Multiplayer | Blokady, autozapis, synchronizacja, kontrola serwerowa | gotowe |
| 7. Biblioteka | Kopiowanie, tooltip, import OP, zaznaczanie, usuwanie | gotowe |
| 8. GIF i testy | Synchronizacja czasu, optymalizacja, testy łącza | gotowe (testy w grze) |
| 9. Dodatki | Import wielu plików (0.8.1); miniatura i podgląd w ekwipunku, ustawienia w grze, efekty ruchu (0.9.0); podgląd w prawdziwym świecie, ALT, woda (0.9.1); własna skala okien, kamera podążająca za obrazem (0.9.2); kotwica przy krawędziach bloku, zasięg 100 (0.9.3); większy podgląd, nieruchome tło, tył lustrzany (0.9.4); obrót co 15° z SHIFT (0.9.5); podgląd obrazów na suficie, widok przez zasłaniające bloki (0.9.6); pełne teksty w ustawieniach (0.9.7); „Kopiuj ścieżkę” w bibliotece (0.9.8); „Kopiuj link dla BBS” (0.9.9); słabsze obrysy, osie widoczne cały czas, ustawienia z biblioteki edytora (0.9.10); osie na wierzchu, przesuwanie i skalowanie w podglądzie (0.9.11); zabezpieczenia, bez komend, oś pod kursorem w obie strony (0.9.12); mniejsze podpowiedzi, dalszy reset kamery, perspektywa na wprost (0.9.13); tunel kamery w ścianie, Widoczność w Transformacji, wytłoczenie Scale Z (0.9.14); zakładka Wygląd: 8 stylów ramki, poświata, zaokrąglone rogi (0.9.15); animacje ramki i tęcza – lokalne (0.9.16); szerszy tunel kamery, Strony i Zasięg obok kotwicy, kursor nie drży (0.9.17); dokładny tunel kamery (ostrosłup do obrazu) (0.9.18); bez znikania ziemi pod obrazem, Strony jako trzy segmenty (0.9.19); dokładny test bloków tunelu (SAT) (0.9.20); sortowanie przezroczystych obrazów, poświata bez zapisu głębi (0.9.21); rozwijany próbnik koloru, edytowany obraz zawsze na wierzchu w podglądzie (0.9.22); usuwanie metadanych i obrót zdjęć z telefonu, kopia zapasowa spisu biblioteki, spokojniejszy zapis presetów (0.9.23). Filmy odłożone | w toku |

## Stawianie

PPM z Media Item: na ścianie obraz przylega do ściany. Na podłodze leży płasko (góra obrazu od stawiającego), gdy
patrzysz wyraźnie w dół (co najmniej 40°); pod mniejszym kątem stoi pionowo. Na suficie analogicznie: patrząc w górę
co najmniej 40° – płasko (czytelny z miejsca stawiania), inaczej wisi pionowo. W powietrzu stoi pionowo przodem do
gracza. CTRL+MMB kopiuje obraz z konfiguracją do ekwipunku. Niebieski obrys pokazuje blok, który powstanie;
półprzezroczysty obraz w miejscu postawienia widać przy przytrzymanym ALT.

Blok obrazu można postawić w wodzie – zostaje zalany jak schody czy płot (woda zostaje też po jego usunięciu).
Wodę można do niego wlać wiadrem, a otoczony co najmniej dwoma źródłami wody wypełnia się sam; płynąca woda
do środka nie wpływa, tak jak w grze bez modów.

## Edytor

PPM z Media Item na obrazie otwiera edytor (serwer przyznaje blokadę jednemu graczowi na obraz; inni widzą
pomarańczowy obrys z kłódką). Podgląd po lewej, zakładki po prawej. Widok *Świat* (domyślny) to okienko na
prawdziwy świat: kamera gry odczepia się od postaci, startuje na wprost obrazu i krąży wokół niego (LPM – obrót,
kółko – przybliżenie, MMB – znów na wprost; przechodzi przez bloki). Kamera podąża za obrazem przy przesuwaniu, skalowaniu
i obrotach (także przy szybkim przeciąganiu obraz nie wychodzi poza podgląd), a własna postać nie zasłania widoku.
Obraz jest na środku okienka także na suficie i na podłodze (kamera przesuwa się równolegle do ekranu, zamiast się
obracać). Gdy między kamerą a obrazem są bloki (np. podłoga pod obrazem na suficie przy oddalaniu), w podglądzie
są wycinane – widać obraz zamiast czarnego ekranu.
Dookoła okna edytora widać nieruchomy widok postaci z chwili otwarcia – świat w tle nie jeździ razem z kamerą podglądu.
Okno edytora ma do 620×340 pikseli GUI; panel ustawień ma stałą szerokość, resztę zajmuje podgląd. W świecie widać też słaby obrys obrazu i bloku (w edytorze obrysy i wypełnienie są przygaszone), punkt zakotwiczenia
oraz osie X/Y/Z z literami w ramkach – rysowane na wierzchu (widać je także w ziemi), krótkie cały czas, a oś pola pod
kursorem odrobinę grubsza, jaśniejsza i dłuższa w obie strony. W podglądzie SHIFT + LPM przesuwa obraz, SHIFT + kółko go skaluje; podpowiedzi
sterowania pokazują się po najechaniu kursorem na podgląd; tył jednostronnego obrazu jest w trakcie edycji półprzezroczysty. Zakładka *Widoczność*: jedna albo dwie strony,
a przy dwóch – tył *czytelny* (domyślnie; tekst czyta się normalnie z obu stron) albo *lustrzany* (prawdziwe odbicie
przodu, lepsze dla niektórych zdjęć).
Widok *Schemat* to dawny podgląd 3D na ciemnym tle (siatka, osie, blok podłoża). Krycie jest w zakładce
*Transformacja*. Punkt zakotwiczenia: wybrany punkt obrazu trafia w ten sam punkt bloku (lewa kotwica – przy
lewej krawędzi bloku, prawa – przy prawej, górna – przy górnej); obraz 1×1 przy każdej kotwicy pokrywa blok. Pola liczbowe: przeciąganie LPM w lewo/prawo (ALT 0,1×, SHIFT 10×; przy obrotach SHIFT przyciąga kąt co 15°), strzałki ‹ ›, dwuklik –
wpis, MMB – reset, ESC w trakcie przeciągania – anulowanie. CTRL+Z / CTRL+SHIFT+Z – 10 operacji, historia znika po
zamknięciu. CTRL+V – link, pliki albo obraz ze schowka (tylko OP). Autozapis do 20 razy na sekundę.

## Animacja GIF

GIF-y są animowane w świecie, w edytorze i w podglądzie biblioteki. Faza liczona jest z czasu gry serwera, więc
wszyscy gracze (także dołączający później) widzą tę samą klatkę. Zakładka *Animacja* w edytorze: prędkość
(0,1–4×), pauza / wznowienie, od początku, zapętlenie (bez pętli animacja zatrzymuje się na ostatniej klatce).
Kopia i preset zachowują ustawienia animacji. Klatki trafiają do karty graficznej stopniowo; GIF większy niż limit
`gifMemoryMb` (domyślnie 128 MB, `config/mediadisplay-client.toml`) jest proporcjonalnie zmniejszany.

## Efekty ruchu

Zakładka *Animacja* w edytorze, dla zdjęć i GIF-ów: *Obrót* (°/s, oś X/Y/Z, przez środek obrazu), *Unoszenie*
(wysokość w blokach i okres), *Drżenie* (siła), *Kołysanie* (kąt i okres, wokół punktu zakotwiczenia), *Pulsowanie*
(% rozmiaru i okres) i *Miganie* (% krycia i okres). Efekty można łączyć; *Wyłącz* zeruje wszystkie. Ruch liczony
jest z czasu gry serwera, więc wszyscy gracze widzą to samo. Kopia i preset zachowują efekty, podlegają też
CTRL+Z. Widok *Schemat* w edytorze pokazuje obraz bez efektów (łatwiej ustawić położenie), w świecie widać je od razu.

## Ekwipunek i ustawienia

Ikona Media Item w ekwipunku i na pasku pokazuje miniaturę przypisanego obrazu; po najechaniu kursorem dymek ma
powiększony podgląd (GIF animowany) i nazwę pliku (przyciętą do szerokości obrazu).

Ustawienia klienta: przycisk *Ustawienia* w bibliotece (także otwartej z edytora – edycja trwa w tle) albo *Konfiguracja* przy MediaDisplay na
liście modów. Zajęte miejsce i liczba plików w cache, limit cache (512 MB, 1, 2, 5, 10 GB, bez limitu; domyślnie
2 GB), automatyczne pobieranie całej biblioteki, wskaźnik pobierania, pamięć na jeden GIF, skala okien moda i
*Wyczyść cache* (drugie kliknięcie potwierdza; z serwera nic nie znika, potrzebne pliki pobiorą się ponownie).

Okna moda (edytor, biblioteka, ustawienia) mają własną skalę, niezależną od skali GUI gry: *Auto* dobiera ją do
rozdzielczości (edytor zajmuje mniej więcej połowę ekranu), można też ustawić stałą 1–6×
(`uiScale` w `config/mediadisplay-client.toml`).

## Biblioteka

SHIFT+PPM w powietrze z Media Item w ręce albo zakładka *Biblioteka* w edytorze. Miniatury z nazwami, powiększony
podgląd po najechaniu (nazwa, format, rozdzielczość, rozmiar, autor importu, data), wyszukiwanie, filtr formatu,
sortowanie, widoki: Wszystkie, Ulubione, Ostatnie, Presety, Foldery. Ulubione i ostatnio używane są osobiste (dla
tego serwera), foldery wspólne. CTRL+klik – wybór/odznaczenie, SHIFT+klik – zakres, CTRL+A – wszystko,
dwuklik – użyj.

PPM na miniaturze (w oknie biblioteki i w zakładce *Biblioteka* edytora) → *Kopiuj ścieżkę*: do schowka trafia
bezwzględna ścieżka pliku, którego używa MediaDisplay, np. dla innego moda. Plik nie jest kopiowany – na serwerze
to plik z cache (`mediadisplay/cache/images|gifs/<SHA-256>.<rozszerzenie>`), w świecie jednoosobowym z folderu
świata (`mediadisplay/files`). Niepobrany plik jest najpierw pobierany, a ścieżka trafia do schowka po pobraniu.
Skopiowany plik nie jest usuwany automatycznie przy limicie cache; znika przy ręcznym czyszczeniu cache albo gdy
materiał zostanie usunięty z biblioteki serwera. Ścieżka działa tylko na tym komputerze.

Gdy wczytany jest mod BBS (McHorse), w tym samym menu jest też *Kopiuj link dla BBS*. BBS nie przyjmuje ścieżek
z dysku, tylko linki `assets:…` względem `config/bbs/assets`, więc MediaDisplay tworzy tam link twardy
`textures/mediadisplay/<nazwa>_<8 znaków SHA-256>.png` do tego samego pliku (bez kopii i bez zajmowania miejsca,
bez uprawnień administratora) i kopiuje do schowka `assets:textures/mediadisplay/…`. Rozszerzenie jest zawsze
`.png`, bo przeglądarka plików BBS pokazuje tylko takie pliki; BBS rozpoznaje format po zawartości (JPG działa,
z GIF-a widać pierwszą klatkę). Plik jest tylko do odczytu, żeby edytor tekstur BBS nie nadpisał danych MediaDisplay
(MediaDisplay sam zdejmuje ten atrybut, gdy usuwa swój plik). Wyczyszczenie cache nie psuje obrazu w BBS. Bez BBS
wpisu nie ma i nic nie powstaje w `config/bbs`.

- *Do ręki* – podmienia obraz w trzymanym Media Item (każdy gracz); z edytora *Użyj w obrazie*.
- *Do ekwipunku* – nowe Media Itemy (tryb kreatywny albo OP).
- Presety – w edytorze *Zapisz jako preset*: materiał + skala, obroty, przesunięcia, krycie, punkt zakotwiczenia.
  Wspólne dla serwera; usuwa autor albo OP. Preset postawiony z ręki zachowuje obroty.
- OP: import (link, plik, schowek), *Folder…*, *Zmień nazwę*, *Usuń z serwera* (bez potwierdzenia, bez cofania).
  Usunięcie: znikają wystąpienia w świecie (w niezaładowanych chunkach przy wczytaniu), kopie w ekwipunkach
  zamieniają się w pusty Media Item (gracze offline – przy wejściu), powiązane presety, pobrania i cache klientów
  (plik współdzielony z innym serwerem zostaje).

### Import wielu plików naraz (OP)

- CTRL+V w bibliotece lub edytorze wkleja wszystkie obrazy skopiowane w Eksploratorze (CTRL+C na plikach).
- *Plik…* pozwala zaznaczyć wiele plików (CTRL/SHIFT w oknie wyboru).
- Pliki i foldery można przeciągnąć z Eksploratora prosto do okna biblioteki albo edytora (z folderu brane są
  PNG/JPG/GIF leżące bezpośrednio w nim).

Pliki idą na serwer po kolei przez połączenie gry (działa też na hostingach typu Aternos). Pliki, które już są w
bibliotece, nie są wysyłane ponownie. W stopce widać postęp („plik 3 z 12”), błędy pojedynczych plików trafiają do
czatu, na końcu jest podsumowanie. Edytor po imporcie używa pierwszego pliku. Limit `maxFilesPerImport` (domyślnie
100) w `mediadisplay-server.toml`; odstęp `importCooldownSeconds` obowiązuje między importami, a nie między plikami
jednego importu.

Przy imporcie z pliku znikają dane niewidoczne na obrazie: położenie GPS, data, model aparatu, komentarze. Zdjęcie
z telefonu z zapisanym obrotem jest obracane tak, jak pokazuje je galeria. Jakość pozostałych obrazów się nie zmienia.
Pliki zaimportowane przed 0.9.23 zostają takie, jakie były – trzeba je usunąć i zaimportować ponownie.

Serwer ogranicza tempo pakietów od gracza i odsyła edytorowi poprawioną konfigurację, gdy zmiana wychodzi poza limity.

## Pliki

- Serwer: `world/mediadisplay/` (`files/`, `thumbnails/`, `library.json`, `presets.json`; poprzednie wersje jako `*.bak`, uszkodzone jako `*.uszkodzony-<data>`), limity w `world/serverconfig/mediadisplay-server.toml`
- Klient: `mediadisplay/cache/` w folderze instancji (ulubione i ostatnie w `cache/servers/`), ustawienia w `config/mediadisplay-client.toml`
