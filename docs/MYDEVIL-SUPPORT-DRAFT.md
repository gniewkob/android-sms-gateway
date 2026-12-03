# MyDevil support questions (draft, not submitted)

Dzień dobry,

Chcemy zweryfikować możliwość uruchomienia małej, prywatnej usługi
integracyjnej na naszym istniejącym koncie hostingowym, w odrębnym
środowisku DEV, bez ingerencji w aktualne serwisy.

Proszę o potwierdzenie:
1. Czy dozwolony jest stale działający natywny proces Go oraz osobny,
   lekki proces utrzymaniowy? Jakie mechanizmy nadzoru/restartu są zalecane?
2. Czy proces może nasłuchiwać wyłącznie na lokalnym zarezerwowanym
   porcie TCP, a ruch przyjmować tylko przez domenę typu proxy z HTTPS?
3. Czy proxy obsługuje Server-Sent Events (text/event-stream) bez
   buforowania? Jakie obowiązują limity czasu połączenia i bezczynności?
4. Jaka jest dostępna wersja MySQL/MariaDB i jakie są limity procesów,
   pamięci i połączeń bazodanowych dla takiej usługi?
5. Czy wymagana jest dodatkowa zgoda lub konfiguracja BinExec?

Nie oczekujemy dostępu root ani Docker. Na razie pytamy wyłącznie
o możliwości techniczne, bez zamawiania dodatkowych usług.

Dziękuję.
