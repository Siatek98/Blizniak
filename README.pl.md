# Bliźniak – dwupanelowy menedżer plików telefon ⇄ komputer

[English](README.md)

Natywna aplikacja Android (Kotlin + Jetpack Compose), bez reklam. Łączy się z komputerem przez **SFTP** (serwer SSH),
w domu przez Wi‑Fi, poza domem przez **WireGuard** – podajesz oba adresy, aplikacja sama wybiera ten, który odpowie.

## Najważniejsze funkcje
- **Poziomo (tablet / telefon)**: dwa panele obok siebie; **pionowo**: jeden panel + zakładki „Telefon / Komputer”.
- Każdy panel może pokazywać telefon, kartę SD albo dowolny komputer (ikona źródła w nagłówku panelu).
- **Przeciąganie**: przytrzymaj plik → przeciągnij na drugi panel albo na konkretny folder → „Kopiuj / Przenieś”.
  Przytrzymanie nad folderem ~1 s otwiera go; przy krawędzi lista sama się przewija; pionowo – przeciągnij na zakładkę drugiego panelu.
- **Trzy kropki** przy każdym elemencie: otwórz, otwórz za pomocą, kopiuj/przenieś do drugiego panelu, kopiuj, wytnij,
  zmień nazwę, udostępnij, właściwości, usuń.
- Zaznaczanie wielu (przytrzymanie, potem stuknięcia), schowek z paskiem „Wklej tutaj”, nowe foldery/pliki, sortowanie, siatka, filtr, ukryte pliki, zakładki.
- **Na żywo**: folder na komputerze odświeża się co 2,5 s, na telefonie natychmiast (FileObserver).
- Miniatury zdjęć z komputera, przeglądarka zdjęć z powiększaniem, edytor tekstu (także plików na komputerze).
- Transfery w tle z postępem i prędkością (powiadomienie), anulowanie, konflikty nazw: zastąp / pomiń / zachowaj oba.
- „Udostępnij → Bliźniak” z innej aplikacji → wybierasz folder na komputerze → „Wklej tutaj”.
- Hasła i klucze szyfrowane w Android Keystore; odcisk klucza komputera sprawdzany przy każdym połączeniu.

## Instalacja
1. Skopiuj `Blizniak.apk` na telefon/tablet i zainstaluj (zezwól na instalację z nieznanych źródeł).
2. Przy pierwszym uruchomieniu: „Nadaj dostęp” → włącz **Dostęp do wszystkich plików**.
3. Menu ☰ → **Dodaj komputer**. Adresy i użytkownik są już wpisane (sieć domowa i WireGuard).
   Wybierz „Hasło”, wpisz hasło do komputera → **Testuj** → **Zainstaluj klucz telefonu**.
   Od tej chwili telefon loguje się własnym kluczem, a hasło jest usuwane z telefonu.

Na komputerze nic nie trzeba instalować – wystarczy działający `sshd`.

## Budowanie
```
gradle assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```
Domyślne adresy są w `secrets.properties` (`blizniak.hosts`, `blizniak.user`) – nie trafiają do repozytorium.
