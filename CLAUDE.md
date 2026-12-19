# mokap – pravidlá projektu

Neoficiálny natívny Android klient pre kyberia.sk. **Nie je to WebView wrapper ani prehliadač:**
appka sťahuje stránky kyberie, parsuje ich (Jsoup) a zobrazuje dáta vlastným UI (Compose).

## Nepreklenuteľné pravidlá
- **Žiadne secrets v gite.** Keystore, heslá, API kľúče, `keystore.properties`,
  `google-services.json`, Play service account JSON, session cookies, `anticsrf` tokeny – nič z toho.
  Release podpisovanie číta env premenné `MOKAP_*` alebo lokálny `keystore.properties`.
- **Žiadne súkromné údaje v gite**: emaily, nicky, user ID, príspevky, pošta, prihlasovacie údaje.
  Skutočné HTML stránky od používateľa sa používajú len lokálne na analýzu (mimo repa);
  do `app/src/test/resources/fixtures` idú výhradne umelé vzorky s vymyslenými dátami.
- Appka **neukladá heslo**; drží len session cookies šifrované cez Android Keystore. Prihlasovacie polia
  sú označené pre autofill (`ContentType.Username/Password`) – uložiť ich môže len správca hesiel
  v telefóne so súhlasom používateľa, appka nie.
- Požiadavky a cookies idú výhradne na `https://kyberia.sk` (`UrlPolicy`, `KyberiaCookieJar`).
  Jediná výnimka – rozhodnutie používateľa: nastavenie „Obrázky a videá z iných stránok“ (predvolene **vypnuté**)
  načíta cudzie obrázky a náhľady YouTube v príspevkoch cez `ExternalHttp` – samostatný klient bez cookies, len https
  a len verejné adresy (`PublicAddress`: nie lokálna sieť, loopback, link-local, CGNAT, ULA, 0.0.0.0/8, multicast,
  rezervované rozsahy ani ich IPv4-mapped IPv6 tvar – odkaz v príspevku nesmie z telefónu urobiť sondu do domácej siete).
  Meno s čo i len jednou súkromnou adresou sa odmietne celé; pripojenie použije overené adresy (bez nového lookupu –
  ani DNS rebinding). IP priamo v odkaze a presmerovania kontroluje klient sám, krok po kroku.
  Certificate pinning zámerne nie (kyberia mení certifikáty mimo nás – pin by appku zabil všetkým);
  cleartext aj používateľské CA sú pri targetSdk 36 vypnuté predvolene, network security config netreba.
  Zlyhanie Keystore (`SessionStore`) = stratená session a nové prihlásenie, nikdy pád ani nešifrované uloženie.
- Appka sa nevydáva za oficiálnu aplikáciu kyberie ani nepoužíva jej logo bez súhlasu.
- **`PRIVACY.md`** (verejná URL pre Google Play) a `docs/play/data-safety.md` musia sedieť s tým, čo appka robí:
  každá zmena v tom, čo appka posiela, kam a čo ukladá (nová služba, SDK, analytika, nové lokálne údaje), ich
  aktualizuje v tom istom PR. Kontakt len cez GitHub issues – žiadny e-mail do repa.

## Štruktúra kyberie
- Všetko je node s URL `/id/<ID>/`. Pevné: 19 = bookmarky, 24 = pošta, 8340566 = top K za ~48 h.
- Akcie sa posielajú ako POST `event=<názov>` + skrytý `anticsrf` token z tej istej stránky.
- **Text od používateľov nie je ovládanie stránky** (`UserContent`): odkaz „conf“, SELF, tlačidlo logout ani formulár
  (K, odpoveď, úprava) sa neberú z témy nodu (`#topic`), tiel odpovedí (`.node_body`), pošty (`div.message`) ani Top K
  (`div.item`); SELF ani zo zoznamov s cudzími názvami (last, odpovede, priatelia, people, K). V príspevku ich môže
  napísať hocikto.
- Prihlásená stránka má vždy tlačidlo `event=logout`; hlavička obsahuje odkaz SELF (vlastné ID).
- Prihlásenie: odhlásený `/id/19/` vráti „nemáš práva“ s čistým formulárom (multipart POST,
  `login`, `password`, rádio `login_type` = `name`|`id`, `event=login`). Hlavná stránka sa na login
  nepoužíva. Appka ponúka Nick/ID (niektoré nicky sa napísať nedajú); na prihlasovanie si pamätá len voľbu, nie nick/ID.
- **Vlastné ID** (`OwnId`, `OwnIdStore`): odkaz SELF v hlavičke nemá každá šablóna. ID sa počas session nemení → zistí
  sa **raz pri prihlásení** a drží šifrovane so session (`SessionStore`, koniec cookies ho zmaže): prihlásenie cez ID =
  napísané ID; nickom = SELF, inak people (/id/27/) podľa nicku (+1 požiadavka len pri prihlásení, jediný zhodný riadok).
  SELF na stránke má vždy prednosť a uložené ID obnoví. Nick sa neukladá. Ťuknutie na „K N“ (K_wallet) v hornej lište
  otvorí tvoj node `/id/<vlastné ID>/` v appke („domov“); bez známeho ID je to len text. Session spred tejto zmeny bez SELF ID nemá,
  kým sa neprihlási znova (pošta si ho domyslí zo správ, úprava z „conf“).
- `/id/19/` obsahuje aj blok „Last 10 user submissions children“ (`div.user_sub_child`): avatar
  autora odpovede, odkaz na **tvoj** príspevok (nie na odpoveď) a úryvok textu. Počítadlá pred `<br>`:
  `[<span>1K</span>]` = počet K, `[<span>2</span>]` (bez K) = počet odpovedí pod odpoveďou. Odpoveď novšia ako
  posledná návšteva /id/19/ má pred odkazom ešte `<a class=most_important>NEW</a>` (/id/3579407/) – nie je to príspevok.
- Blok „Last“ (`div.last`) = 10 najnovších príspevkov na celej kyberii: avatar s `title="nick | čas - dátum"`,
  odkaz na príspevok, „in“, odkaz na rodiča, čas, úryvok. Celý last je na `/id/35/`.
- **K** (`MyKParser`, `TopKParser`, `KScreen`): „Tvoje K“ = blok `div.module_your_k_nodes` na /id/19/ (`get_temp_k`):
  `<span class=most_important>N k</span> <a href=/id/ID/>názov</a> Mk <br>` (za hodinu / celkovo). Interval sa posiela
  len POST-om a kyberia ho neukladá – GET /id/19/ dá vždy 1 h; appka zatiaľ len tú (iný interval = možno nastavenie neskôr).
  „Top K“ = /id/8340566/: `div.item` s `div.icon-k` (avatar, „24 k“) a `div.title` (`<a>`príspevok, „in“ `<a>`rodič,
  „by“ `<a>`autor, „created: …“, „- 3ch“) + `div.content`. Sťahuje sa **len pri prepnutí na Top K** (staršie ako 5 min),
  nikdy v pozadí; po ňom `Presence`. **+K v Top K** ako web (`ajaxK`): urlencoded POST `/id/<node>/` s `event=K`
  a `anticsrf` (token zo stránky Top K, `TopKPage`), jednorazový. Top K neukazuje, komu si K dal; výsledok z vrátenej
  stránky nodu (`NodeOutcomes.kFromList`): počet narástol = dané, rovnaký s „-❤️“ = K od teba už bolo, „K ✓“ ostáva
  aj po obnovení zoznamu. Na Top K sa K podľa používateľa nedá odobrať – `event=K` len pridáva.
  Záložka K sa pri každom otvorení začne podľa nastavenia „Záložka K → Po otvorení ukázať“ (`Settings.kStart`:
  Tvoje K / Top K, predvolene **Top K** – spätná väzba testerov; „Za N h“ ako voľba nie). Pri odchode zo záložky
  `TopKViewModel.resetToStart`.
  **„Za N h“** (tretí prepínač v záložke K: Tvoje K · Za N h · Top K; `KHoursViewModel`, `MyKRepository`): ten istý
  blok za N hodín (nastavenie v „Pokročilé“, 6–168 h, predvolene 24; text prepínača sa mení s ním). Ako web po „Hour“: formulár s intervalom je
  vnorený vo formulári bookmarkov, takže POST /id/19/ s `anticsrf`, `interval`, `template_event=Hour` (bez `event` –
  nič sa nemení). Token z poslednej /id/19/ v pamäti (`BookmarksPage.anticsrf`), inak najprv GET. Sťahuje sa **len
  pri prepnutí naň** (najviac raz za minútu, hneď po zmene intervalu), nikdy v pozadí; po ňom `Presence`.
  Kyberia pri tom prechádza všetky K za interval – preto najviac týždeň. Jediný POST v pozadí je dobiehanie
  K notifikácií po výpadku (najviac 24 h, pozri „K notifikácie“).
- Titulok stránky je `<názov> :: <motto>`; motto sa strieda a appka ho ukazuje pod názvom záložky.
- `/id/19/` má aj blok „Friends“ (`div.active_friend`): avatar+nick, `[odkaz]` na node, kde
  priateľ práve je, a čas (napr. `84m39s`). Avatary sú animované GIFy (Coil + disková cache).
- People (`/id/27/`): zoznamy `<b>friends</b>` a `<b>users</b>` (`div.user-list`), každý človek
  `div[data-idle=sekundy]` s nickom v `td.important`, avatarom a `[odkaz]` na node, kde je.
- Populated (`/id/4830026/`): JS pole `var tags = [[ID,'názov'],…]`, jedna položka za človeka; `(68/110)` =
  ľudia vo verejných nodoch / online. Appka to spočíta ako „Tu sa práve diskutuje“.
- People a populated sa sťahujú **len na požiadanie** (prepínač vo Friends), nikdy v pozadí.
- „Kde je“ (`user_action`) nastaví kyberia pri **každom** zobrazení nodu (`display.inc`) na jeho názov.
  `Presence` na konci každého obnovenia (appka, pozadie, strážca, people/populated) načíta prázdny node
  „používa MOKAP“ (`KyberiaUrls.PRESENCE_ID`), aby priatelia videli mokap namiesto „bookmarks“. Výnimka z pravidla
  o požiadavkách – rozhodnutie používateľa: +1 malá požiadavka na obnovenie, prepínač v nastaveniach (predvolene
  zapnutý). Chyba pri ňom obnovenie nepokazí. Node so šablónou /id/19/ nefunguje (živá /id/19/ má prispôsobiteľnú šablónu).
- **Node v appke** (`NodeParser`, `NodeScreen`): názov z `<title>`, vlastník/rodič/čas z `tr#sidebar_*` („owner:“ – riadok
  „viewed by:“ má tiež id `sidebar_owner`), K a „total children::“ v `span.node_info2`, obsah v `div#topic`, odpovede ako
  vnorené `li.lvl.levelN` (`node_header`: `node_login`, `node_header_created`, `node_header_k`, `node_header_new`;
  `node_body` bez `small.mood`). Obsah sa **nevykresľuje ako HTML**: `ContentParser` → bloky (text s tučným/šikmým/
  odkazmi, obrázok, embed); skripty a `javascript:` vypadnú, cudzie obrázky a iframe sú len odkaz (nič mimo kyberie
  sa nesťahuje, ak to používateľ nezapne), odkazy na `/id/N` otvárajú node v appke; video ide na stránku YouTube
  (`Embeds.openUrl`, nie embed). Text v `ContentView` (spoločný pre nody, poštu aj Top K) je v `SelectionContainer` –
  dá sa označiť a skopírovať. Ťuknutie na obrázok ho otvorí na celú obrazovku (zväčšenie prstami) s „Uložiť“
  (`ImageSaver`): do galérie Obrázky/mokap cez MediaStore (bez oprávnení, minSdk 29) – najprv z diskovej cache Coilu
  (žiadna požiadavka navyše), inak tým istým klientom ako pri zobrazení (kyberia / `ExternalHttp`); typ podľa prvých
  bajtov (`ImageType`), nikdy HTML, najviac 25 MB. Vlákno do 4 úrovní (`ThreadView.MAX_DEPTH`), hlbšie ako „↳ N ďalších odpovedí“ = otvorí sa
  node tej odpovede; názvy odpovedí sa ukazujú aj automatické („Re[2]: …“, dátum) – pomáhajú v orientácii (želanie
  používateľa). Jedna požiadavka na otvorenie, po nej žiadna `Presence`
  (ručné kliknutie = skutočné „kde je“); kyberia stránkuje odpovede (`listing_amount`, 32 **vrátane
  vnorených**, od najnovšieho vlákna aj s podstromom – pri živej debate je na stránke len pár priamych odpovedí).
  **Staršie odpovede** (`NodeListing`, `NodesViewModel.loadOlder`): tlačidlo „Načítať staršie odpovede“ stiahne ďalšiu
  stránku len na ťuknutie (jedna požiadavka) a pripojí ju pod zoznam bez duplicít – POST bez `event` = obyčajné zobrazenie
  (`display.inc`) s `anticsrf`, `listing_amount=32` napevno (stránky sadnú bez ohľadu na nastavenie používateľa) a
  `get_children_offset` = koľko odpovedí appka už má. Ďalšie sú, kým je načítaných menej ako „total descendants::“
  (`NodePage.descendantsTotal`; bez neho plná posledná stránka) a stránka priniesla niečo nové. Prvá stránka ide
  rovnakým POST-om (bez tokenu GET a staršie len na webe). Po akcii (odpoveď, K, úprava) kyberia vráti prvú stránku
  – už načítané staršie ostanú pod ňou (`NodeListing.merge`). Na webe je samotný node ikonou v hornej lište.
  `NodesViewModel` drží len nody zo zásobníka v `HomeScreen`.
- **Odpovedanie** (`ReplyFormParser`, `NodeRepository.reply`, `Replies`): formulár `formular` s `textarea[name=node_content]`
  kyberia ukáže len s právom zápisu – inak appka odpovedať neponúkne. POST (multipart ako web) posiela **len** `anticsrf`,
  `node_name` (prázdny = „Re: …“ doplní kyberia; vlastný cez „Zmeniť názov“ v editore odpovede alebo zo zdieľanej
  skladby – len pri pridávaní, úprava názvu nie), `node_content`, `template_id` (4), `node_parent`, voliteľne `no_html=yes`
  a `node_chosen[]` (odpoveď na odpoveď) a `event=add` – nikdy celý formulár: obsahuje aj tlačidlá K/put/delete_hardlink,
  výber bookmarkov a zaškrtávacie `node_chosen[]` pri odpovediach. Text ide ako na webe (HTML cez kyberiin `htmlparse`, nové riadky cez `nl2br`). Chyba („Chyba HTML
  syntaxe!“, prázdny obsah) je v hlavičke `center > span.most_important`. Úspech = na vrátenej stránke je nová odpoveď
  od teba (autor = vlastné ID alebo „conf“ v jej hlavičke); inak „nepotvrdené“. POST je `oneShot` (OkHttp ho po chybe spojenia neopakuje) a appka ho nikdy neposiela
  znova sama – pri chybe siete nevieme, či prešiel. Text v editore sa zahodí len po potvrdenom odoslaní.
  Po potvrdenom odoslaní zoznam odroluje na novú odpoveď (`NodeUiState.newReply`) – pre istotu; v node sa nová
  odpoveď podľa používateľa ukazovala aj tak (na rozdiel od pošty, kde pribudne nad prvú viditeľnú).
- **K** (`NodeActionsParser`, `NodeRepository.giveK`): len **dať**, nikdy odobrať (odobratie je na kyberii penalizované)
  a vždy po potvrdení. Na živej kyberii sa po K tlačidlo pri počte K zmení z „K+❤️“ (`event=K`) na „-❤️“
  (`event=revoKe`) – to je to webové „druhé stlačenie“ = odobratie. Appka `revoKe` **nikdy** neposiela; node s `revoKe`
  = K už je od teba (`NodePage.kGiven`, v appke „K ✓“, +K sa neponúkne) – bez stránky navyše (given_K netreba).
  Pri odpovediach stránka stav neukazuje: appka si pamätá K dané v relácii a pokles počtu K hlási. Node: formulár s tlačidlom K pri počte K (`span.node_info2`, mimo
  `formular`) → `anticsrf` + `event=K`. Odpoveď: `formular` + presne jedno `node_chosen[]` + `event=K` (`K.inc` dá K
  každému zaškrtnutému). Chyby („datanode uz si k udelil“, „nemas k“) v hlavičke; úspech = počet K narástol. K sebe
  appka ponúka tiež (kyberia to dovolí, používateľ to chce – aj v Top K). Na stránke je jeden `anticsrf` pre celú session – chýba vo formulári → vezme sa z inej časti stránky.
- **Úprava vlastného príspevku**: príspevok sa smie upravovať, keď má odkaz **„conf“** (`/id/N/<šablóna>`,
  `NodeActionsParser.confTemplate`) – node pri názve, odpoveď v hlavičke (vedľa „UP“); kyberia ho ukáže len tomu, kto
  smie. Záloha: vlastné ID (SELF alebo zistené pri prihlásení) = `ownerId`/`authorId`. Šablóna „conf“ sa **líši podľa
  používateľa** – berie sa z odkazu (1961033 bola len zo vzorky jedného používateľa, ostáva ako náhradná). „conf“
  stránka (`KyberiaUrls.configure`) má formulár s pôvodným textom (`textarea[name=node_content]`) a
  `event=configure_content` → POST len `anticsrf`, `node_content`, `event`. Ak formulár chýba, kyberia úpravu
  neponúkla. Po úprave odpovede sa node, v ktorom je, stiahne znova. Kyberia si starú verziu ukladá (tiamat).
- **Téma vs. diskusia**: samotný node (fórum, článok, príspevok – šablóna z `tr#sidebar_template`) je v orámovanej
  karte; pod ňou „Diskusia · N odpovedí“ – kyberia rozlišuje node a submission (šablóna 4). Dlhý úvodník (nie príspevok,
  šablóna ≠ 4) sa zbalí s „Zobraziť celý úvod“ – podľa nameranej výšky (aj s obrázkami), nie odhadu znakov: vyšší ako
  180 dp (~8 riadkov) sa ukáže len na 120 dp (~5 riadkov); používateľovi sa pôvodné ~900 znakov / 220 dp zdalo málo. Na rodiča vedie len zelená
  šípka v hornej lište (`tr#sidebar_parent`, želanie používateľa: jeden navigačný prvok, nie dva) – node otvorený
  zo zoznamu nemá rodiča v zásobníku.
- Pošta: `GET /ajax/check_new_mail.php` (web ho volá raz za minútu) vráti
  `<počet nových>;<nick posledného odosielateľa>;…` alebo `offline`. Nick ide len do notifikácie
  („Nová pošta od …“), nikam sa neukladá; posledné pole nemá overený význam. `offline` session
  nezahadzuje. Do testov/gitu len vymyslené nicky. Kontrola beží v pozadí a **aj po obnovení otvorenej appky**
  (`NewsChecker.syncMail`, pár bajtov), aby notifikácia zmizla hneď, keď si poštu prečítal na webe; počet je aj na
  záložke Pošta (`NewsTracker.unreadMail`). Notifikácia otvorí poštu v appke.
- **Pošta v appke** (`MailParser`, `MailRepository`, `MailScreen`): `/id/24/` sa stiahne **len pri otvorení záložky**
  (najviac raz za 30 s) – kyberia ju tým, ako web, označí ako prečítanú (`AppContainer.mailRead` zruší notifikáciu
  a číslo). Správa = `div.message`: `img.mail_avatar` (odosielateľ), `div.header` s odkazmi
  `javascript:chngto('nick','ID')` odosielateľa a adresáta („-->“), voliteľne `[location:: …]`, checkbox `message[ID]`,
  čas a `span.most_important` **NEW** (prichádzajúca nevidená) / **UNREAD** (tvoja, adresát ešte nečítal); text v
  `div.content`. Prvá stránka = 32 správ, staršie na webe. Vlastné ID (smer správy, komu odpovedať) z odkazu SELF, inak
  zistené pri prihlásení, inak zo správ (`MailParser.selfFromMails`: UNREAD = tvoja, NEW = tebe, inak ten, kto je pri
  každej správe). Nič z toho nie je natvrdo – appka nesmie fungovať len pre jeden účet. Odoslanie: `formular` (multipart) → POST **len** `anticsrf`,
  `mail_to`, `mail_to_type` (`id` pri odpovedi – ID druhej strany, `name` pri novej správe s nickom), `mail_text`,
  voliteľne `no_html=yes` a `event=send` (formulár má aj `delete_mail`, stránkovanie…). `oneShot`, nikdy znova samo;
  úspech = v vrátenej pošte je nová správa od teba alebo adresovaná tomu, komu si písal (stačí aj bez vlastného ID),
  chyba v hlavičke. Odpoveď na odoslanie novú správu niekedy neukáže
  → appka raz počká 3 s a poštu načíta znova (`MailOutcomes.recheck`, 1 GET, len pri nepotvrdenom –
  používateľ chce len jedno). Keď sa zmení najnovšia správa (odoslaná, obnovenie), zoznam vyroluje hore – nová
  správa pribudne nad prvú viditeľnú a bez toho by ju nebolo vidieť (to bol hlavný dôvod zmätku pri odosielaní – tester
  ju poslal 4×). Po nepotvrdenom odoslaní alebo chybe siete sa ďalšie „Odoslať“ najprv pýta (`TextSheet.confirmResend`)
  – v pošte aj pri odpovediach v node. Správy len v pamäti, nikam sa neukladajú;
  vzorky skutočnej pošty len lokálne – do gitu ani nick, ani text.
- **Odkaz na kyberiu** (`KyberiaTarget.linkIn`, aj bez https, nie „notkyberia.sk“) vložený do hľadania v bookmarkoch
  rovno otvorí node; napísané číslo v hľadaní ponúkne „Otvoriť node /id/N“ (issue #82). Zdieľanie odkazu z prehliadača
  do mokapu zámerne nie (rozhodnutie používateľa – nemá prínos).
- **Zdieľanie hudby** (`MusicShare`, `SharedMusic`, intent-filter `ACTION_SEND text/plain` na `MainActivity`, štítok
  „mokap – hudba“): odkaz z YouTube / YouTube Music (youtu.be, watch, shorts, embed, music.youtube.com) → ID videa →
  príspevok = embed iframe ako z YouTube „Vložiť“, **bez `si`/`is`** (sledovanie). Názov príspevku (`node_name`)
  z `EXTRA_SUBJECT`, ak ho appka poslala (YT Music: „Check out <skladba>“ – fráza sa odreže; interpret v zdieľaní
  nie je, oEmbed zatiaľ nie – rozhodnutie používateľa), inak ho používateľ dopíše. Iný odkaz (Spotify…) ostane, ako prišiel, a sheet
  ponúkne „Nájsť na YouTube“ – **len otvorí** vyhľadávanie (prehliadač/appka YouTube), mokap z YouTube nič nesťahuje
  (žiadny API kľúč, žiadne parsovanie YouTube – rozhodnutie používateľa); nájdené video sa nazdieľa späť. Cieľ =
  Pokročilé → **Ciele na kyberii** → „Hudba – fórum“ (`Settings.musicNodeId`, predvolene 2007674, číslo alebo odkaz,
  prázdne = vypnuté; ďalšie workflowy pribudnú sem). Otvorí sa node cieľa s predvyplnenou odpoveďou – **nikdy
  automaticky neodošle**. Bez práva zápisu len hláška.
- Avatary: prepínač animácie (vypnutá = prvý snímok cez `BitmapFactoryDecoder`) a „len cez Wi-Fi“
  (na meranej sieti len z diskovej cache, `networkCachePolicy(DISABLED)`); `LocalAvatarOptions`.

## Technické
- `applicationId` / `namespace`: `sk.ntnlabs.kyberia` (po vydaní na Play sa nesmie meniť).
- Verzie v `gradle/libs.versions.toml`. AGP 9 má vstavaný Kotlin – neaplikovať
  `org.jetbrains.kotlin.android`; verzia KGP (root `buildscript`) a Compose compiler pluginu musí byť rovnaká.
- `parse/` a čistá logika v `data/` nesmú závisieť od Android API – majú JVM unit testy.
- Notifikácie sú lokálne (WorkManager, interval 15–60 min z nastavení – 15 je minimum Androidu),
  žiadny Firebase. Každý typ má vlastný kanál; jednotlivé odpovede/fóra otvárajú node v appke, pošta záložku Pošta.
  Ťuknutie na notifikáciu **vždy** stiahne to, o čom je (aj bez „obnoviť pri otvorení“ a aj keď bola záložka či node
  otvorený už predtým): pošta len poštu, node len ten node (`nodes.load`), ostatné /id/19/ – nič navyše.
  Odpoveď otvorí tvoj príspevok (ID odpovede /id/19/ nedáva) a posunie sa na ňu (`ReplyFocus` v intente: autor +
  úryvok; `ReplyFocusFinder` – zhoda začiatku úryvku od autora, inak jeho prvá nová odpoveď; hľadá sa až v čerstvo
  stiahnutom node). Súhrn odpovedí, ktoré sú všetky pod jedným príspevkom, otvorí rovno ten node (príspevok v extras
  každej notifikácie); pod viacerými záložku Odpovede.
- Kontrolu robí `NewsChecker` (mutex), volá ho `CheckWorker` a strážca session (`SessionGuardReceiver`). Pod tým
  istým mutexom je aj obnovenie /id/19/ v appke (`loadForApp`) a pošta (`syncMail`) – súbeh by staršou stránkou
  prepísal novšiu a K či pošta by zazvonili dvakrát. Strážca je broadcast (`goAsync`, limit Androidu ~60 s): ukončí ho
  najneskôr po 45 s, kontrola dobehne, ak ju Android nechá (expedited WorkManager nie – pod Androidom 12 by chcel
  foreground službu s notifikáciou a oprávnením).
- **Kyberia odhlási pri načítaní stránky, ak od predošlého ubehli > 2 h** (`LOGOUT_IDLE_SEC = 7200`,
  `$_SESSION['last_request']` v zdrojákoch Kyberia-bloodline; AJAX pošty sa nepočíta). Android kontroly
  v Doze/standby odkladá aj na hodiny → **strážca session**: jeden budík `setAndAllowWhileIdle` na
  „posledná úspešná požiadavka + 100 min“, každé načítanie ho posunie. Pri bežných kontrolách sa nespustí
  (0 požiadaviek navyše). Tichý režim = žiadne notifikácie; jediná požiadavka je strážca.
- `LatestPage` = posledná /id/19/ v pamäti, zdieľaná kontrolou v pozadí aj appkou (čo stiahne jedna,
  ukáže druhá). Zelený pruh nad záložkami rastie do ďalšieho obnovenia (interval z nastavení); v otvorenej
  appke sa po naplnení obnoví sama. Kontrola v pozadí preskočí /id/19/, ak ju appka stiahla nedávno.
- Bodka na záložke (Bookmarky, Odpovede, Last) = novinka od poslednej návštevy záložky (`TabChanges`).
- **Cieľ je telefón v predvolenom stave** (šetrič dát, optimalizácia batérie, Doze) – appka v ňom nesmie skolabovať
  (falošné odhlásenia, zlé notifikácie, zbytočné budenie). Výnimky od používateľa (dáta, batéria) ju môžu len zlepšiť;
  appka o nich informuje a radí, ale nepočíta s nimi. Strážca po chybe siete skúša znova len do termínu odhlásenia
  (`SessionGuard.retryAfter`), potom už nič – odhlásenie zistí kontrola so sieťou alebo appka pri otvorení.
- **Výpadok siete alebo kyberie je bežný stav** – appka naň reaguje pasívne (strážca to skúsi znova, pri odhlásení
  notifikácia). Žiadne obchádzanie DNS (DoH, Cloudflare, cache IP) a žiadne automatické prihlasovanie
  (ani heslom zo správcu hesiel) – rozhodnutie používateľa.
- **Žiadny pravidelný keepalive** a žiadne zbytočné požiadavky – kyberia má obmedzený hosting; pri každej
  novej funkcii zvažuj záťaž servera (1000 používateľov × interval). Strážca session je výnimka len
  pre prípad, keď by inak prišlo odhlásenie.
- Odpovede kyberie majú strop (`LimitedInputStream`): stránka 6 MB, AJAX pošty 64 kB. Nad ním `PageTooLargeException`
  (chyba ako výpadok, nie pád na pamäť; node sa dá otvoriť na webe).
- Session sa zahodí **len** pri `PageKind.LOGGED_OUT` (prihlasovací formulár na stránke);
  `UNKNOWN` stránka je dočasná chyba. Výsledky kontrol ide do `DiagnosticsStore` (bez osobných údajov).
  `LogoutDetail`: odhlásenie pri nečinnosti kyberia robí presmerovaním na `/` (`logout.inc`), zmiznutá session
  ukáže login bez presmerovania. Diagnostika sa nemaže a je dostupná aj z prihlasovacej obrazovky;
  text sa dá označiť a „Kopírovať diagnostiku“ ju celú vloží do schránky (na hlásenie chyby – appka nič neposiela).
- Cookie jar zahadzuje `jabber_login` a `jabber_password` (web ich nastavuje pri prihlásení, druhá je MD5 z hesla).
  Po konci session (`endSession`) neprijíma cookies až do ďalšieho prihlásenia (`clear`) – odpoveď súbežnej
  požiadavky by inak session po reštarte „oživila“.
- **Šetrič dát** bez výnimky pre mokap zakáže appke na pozadí sieť na mobilných dátach – strážca session vtedy nepomôže.
  Appka to len oznámi (riadok v nastaveniach, text a tlačidlo v notifikácii o odhlásení) a otvorí systémové
  „neobmedzené dáta“ (`NetworkProbe.unrestrictedDataIntent`); sama nič neobchádza.
- **K notifikácie** (`KNews`, `KCatchUp`, `NewsTracker.updateK`, `Notifier.k`): z bloku „Tvoje K“ na /id/19/ – snímka
  celkových K príspevkov z posledného bloku; nárast = notifikácia. Jedna na príspevok („Má teraz N K (+x)“), každá
  zmena ju prepíše **a zazvoní** (používateľ chce vedieť o každej zmene), zhodená sa pri ďalšom K ukáže nová; sama
  nezmizne (K o 3:00 musí ráno svietiť) – len ťuknutím (otvorí príspevok), zhodením alebo keď sú na obrazovke tvoje K
  (záložka K mimo Top K).
  Hodinový blok by K z noci stratil (tichý režim nekontroluje, Doze odkladá) → **dobiehanie**: keď od posledného
  spracovania K ubehlo > 70 min, /id/19/ sa načíta (kontrola aj appka, `NewsChecker.loadForApp`) **namiesto GET**
  POST-om ako „Za N h“ s intervalom za celý výpadok (najviac 24 h) – **žiadna požiadavka navyše** (nápad používateľa).
  Token (`anticsrf`, jeden na session) je uložený šifrovane so session (`SessionStore`/`SessionTokenStore`, zmaže ho
  koniec cookies) – ráno býva proces zabitý a v pamäti nič. Odpoveď musí byť /id/19/ s blokom K (`MyKParser.hasBlock`),
  inak obyčajný GET (+1 len pri chybe) a K z medzery sa stratia. „Tvoje K“ potom ukáže blok za celý výpadok
  (`BookmarksPage.myKHours`, „Od poslednej kontroly – za posledných N h“). V tichom režime sa K nespracúvajú vôbec.
  Prepínač „K na moje príspevky“ (predvolene zapnutý); vypnutý = bez dobiehania.
- ID notifikácie na node = základ typu + celé číslo nodu (`Notifier`, rozsah 10⁸) – dva nody si notifikáciu
  neprepíšu; staré ID (posledné 4 číslice) sa pri štarte zrušia.
- Notifikácie ukazujú stav, nie prírastok: fórum celkový počet nových (ako „N NEW Child“), prečítané fórum svoju
  notifikáciu zruší, pošta pri čiastočnom prečítaní potichu opraví číslo; po prihlásení zmizne stará „Odhlásilo ťa“.
  Odpovede zmiznú po otvorení záložky Odpovede, „priateľ online“, keď z nej nikto nie je online (ID v extras
  notifikácie, `cancelGoneFriends`).
- Chyba kontroly na pozadí zapíše do diagnostiky aj stav siete (`NetworkProbe`: bez siete / zablokovaná pre appku,
  Doze, šetriče, standby bucket) – „Unable to resolve host“ inak nerozlíši offline telefón od zákazu Androidu.
- Čas pri priateľoch je **nečinnosť** (idle); zoznam je zoradený od najaktívnejšieho.
- Appka beží vždy so slovenským locale (`AppLocale` v `attachBaseContext` aplikácie aj aktivity) – inak by
  Android vyberal tvar plurálu podľa jazyka telefónu („2 ľudí“ v anglickom telefóne).
- Odkazy na web idú cez `Web.open` s `Browser.EXTRA_APPLICATION_ID` – Chromium prehliadače (Chrome, Brave)
  ich otvárajú v tej istej karte namiesto novej.
- UI je pre mobil: každá oblasť má vlastnú záložku (Bookmarky, Odpovede, Last, Pošta, K, Friends),
  v spodnej lište len ikony (popis pre čítačku).
  Lišta záložiek je aj v nodoch (cesta „domov“): pri rolovaní dole sa schová, pri rolovaní hore a pri novom node
  vysunie; ťuknutie zavrie všetky nody a prepne záložku. **Návrat z nodov** (zavretý posledný node) stiahne /id/19/
  aj bez „obnoviť pri otvorení“ – čítanie fór mení počty nových (želanie používateľa); pri Pošte nie.
  Bookmarky predvolene A–Z (slovenský Collator); radenie/filter si appka pamätá v nastaveniach.
- NSFW: **len názov samotného nodu** obsahuje „NSFW“ (samostatné slovo, `Nsfw`) – nikdy obsah, úryvky
  ani rodič (NSFW sa dedí, všetko aj tak nechytíme; v textoch priveľa omylov). V názvoch sa ukazuje 🔞;
  prepínač „Skryť NSFW“ (predvolene zapnutý) node vyradí zo zoznamov, notifikácií aj bodiek na záložkách.
- Téma „Tlmená“ = tmavá s nízkym jasom textu, farieb aj avatarov (`LocalDimImages`).
- CI: `.github/workflows/android.yml` – na push/PR len gitleaks, lint a unit testy.
  Gradle cache cez `setup-java` (`cache: gradle`); `gradle/actions` nepoužívať – od v6 má proprietárne
  cachovanie. `gradle-wrapper.jar` sa v CI overuje proti oficiálnemu sha256 od Gradle, gitleaks proti sha256 v workflowe
  (`GITLEAKS_SHA256` – pri zmene verzie z jej `checksums.txt`). Actions sú pripnuté na commit s verziou v komentári
  (tag sa dá presunúť); Dependabot (github-actions) ich aktualizuje. Job `apk` podpisuje **len kód z `main`** (Run workflow
  na `main`, tag `apk-*` na commite z `main`); iná vetva dostane nepodpísané APK a secrets nevidí.
- **CLAUDE.md musí sedieť s kódom**: CI (`.github/scripts/claude_md_refs.py`) overí, že každé meno z kódu v backtickoch
  (`Trieda`, `Trieda.člen`) a každý súbor repa tu spomenutý existuje. Pri premenovaní či zmazaní uprav aj tento súbor;
  súbory, ktoré v repe byť nesmú (secrets), sú v skripte vymenované.
- Hotové kolo zmien sa hneď zlučuje do `main` cez PR (merge commit, po zelenom CI); dlhé vetvy nedržíme.
- PR, commity a dokumenty v repe opisujú kód a appku – nič o používateľovi osobne (jeho postupy, čo urobil či nie).
- Spätná väzba: GitHub issues so šablónami Chyba/Nápad (`.github/ISSUE_TEMPLATE`, prázdne issue vypnuté – obe
  pripomínajú, že issue je verejné). V appke prvý riadok nastavení „Nahlásiť chybu alebo nápad“ (nie ikona v hornej lište – tá ostáva čistá) otvorí výber šablóny
  v prehliadači – appka nič neposiela ani nepredvypĺňa. Nicky a texty z issues do kódu ani fixtures nepatria.
- Dependabot: patch a minor verzie zlučuj sám po zelenom CI; major verzie najprv vysvetli používateľovi
  (zmeny, licencia, riziko) a čakaj na súhlas.
- Verzia `major.minor.build` + kódové meno: major, minor a meno vo `version.properties` (teraz 0.8 „Capable Capybara“)
  **mení len používateľ**. Build = `github.run_number` (job `apk` ho dáva ako `MOKAP_BUILD_NUMBER`), štvormiestne;
  inde 0, aby sa BuildConfig nemenil. `versionCode` = major·10⁷ + minor·10⁵ + build. V nastaveniach sú verzia
  a diagnostika v sekcii „Pokročilé“, predvolene zbalenej.
- **APK sa builduje iba so súhlasom používateľa.** Pred každým buildom APK sa najprv opýtaj;
  build spúšťa job `apk` cez `workflow_dispatch` (Actions → Android CI → Run workflow) alebo
  push tagu `apk-*`; vyrobí debug aj release APK, vypíše audit oprávnení a nahrá `mokap-debug-apk`.
  S repository secrets `MOKAP_KEYSTORE_BASE64` + `MOKAP_KEYSTORE_PASSWORD`/`MOKAP_KEY_ALIAS`/`MOKAP_KEY_PASSWORD`
  podpíše release upload kľúčom a nahrá aj `mokap-release-aab` (Google Play, Play App Signing). Upload kľúč
  vyrába a drží používateľ – nikdy nejde cez Clauda, do gitu ani do logov. Release AAB nesie aj R8 mapovanie.
  **Native symboly nie sú a byť nemôžu:** jediný native kód je `libandroidx.graphics.path.so` (Compose) a AndroidX ho
  dodáva už orezaný – AGP z neho nič nevytiahne („already been stripped“), varovanie Play o debug symboloch je neškodné.
  **„Čo je nové“** (Play Release notes) je v `docs/play/whats-new.txt`, **len po slovensky** v šablóne používateľa:
  blok `<sk>`…`</sk>` (iné značky ako `<br>` netreba – Play berie riadky tak, ako sú), „Beta verzia, N-tý push na
  Google Play Developer Konzole“, „Codename: …“, prázdny riadok a zmeny od posledného buildu pre používateľov
  (bez technických detailov); ≤ 500 znakov
  (`.github/scripts/whats_new.py` ho overí v checks, job `apk` ho vypíše do súhrnu behu). Pred každým buildom
  ho aktualizuj; poradie pushu vedie používateľ (posledný v Play: build 0.8.0405 = dvanásty push; ďalší trinásty – číslo určuje používateľ).
  **Pred každým buildom sa spýtaj, ktorý build je posledný v Play**, a zmeny aj poradie pushu píš od neho.
  `ndk.debugSymbolLevel = SYMBOL_TABLE` ostáva pre prípad knižnice so symbolmi; NDK dáva job `apk` z runnera
  (`MOKAP_NDK_PATH`/`MOKAP_NDK_VERSION` → `ndkPath`/`ndkVersion` – AGP chce, aby sedeli). Krok „Native symboly v AAB“ len vypíše stav.
