#!/usr/bin/env python3
"""Makes helper/assets/words.bin, which wording/Wording.java uses to tell Spanish from English.

Built only from Debian's public word lists (packages wspanish, wbritish, wamerican), never from
anyone's cards:  apt install wspanish wbritish wamerican && python3 tools/make_words.py

Format, big endian: count + sorted 32-bit hashes of Spanish words, the same for English, then
16384 signed bytes: how Spanish (+) or English (-) each hashed letter triple is.
"""
import collections, math, struct, unicodedata, pathlib

BUCKETS = 16384


def fnv(s):
    h = 0x811C9DC5
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x01000193) & 0xFFFFFFFF
    return h


def words(*names):
    out = set()
    for n in names:
        for w in open("/usr/share/dict/" + n, encoding="utf-8"):
            w = unicodedata.normalize("NFC", w.strip())
            if w.isalpha():
                out.add(w.lower())
    return out


def triples(w):
    w = "^" + w + "$"
    return [fnv(w[i:i + 3]) % BUCKETS for i in range(len(w) - 2)]


def irregular_forms():
    """Forms of common irregular verbs. Their letters look English ("anduve", "quise"), so the triples get them wrong."""
    out = set()
    # Stems of the preterite and the past subjunctive
    for stem in ("tuv estuv anduv sup pud pus hub cup quis vin mantuv obtuv detuv contuv retuv sostuv entretuv "
                 "propus supus compus dispus impus opus expus convin intervin previn").split():
        out |= {stem + e for e in "e iste o imos isteis ieron iera ieras ieran iese ieses iesen".split()}
    for stem in "hic deshic satisfic".split():
        out |= {stem + e for e in "e iste imos isteis ieron iera ieras ieran iese ieses iesen".split()} | {stem[:-1] + "zo"}
    for stem in "dij traj conduj produj traduj reduj introduj predij contradij atraj distraj".split() + ["fu"]:
        out |= {stem + e for e in "iste o imos isteis eron era eras eran ese eses esen".split()}
    out |= {stem + "e" for stem in "dij predij contradij traj atraj distraj conduj produj traduj reduj introduj".split()} | {"fui", "fue"}
    out.remove("fuo")
    # Stems of the future and the conditional; those with an accent are known by it
    out |= {stem + "emos" for stem in "tendr vendr pondr podr sabr habr querr har dir saldr valdr cabr".split()}
    # The first person of the present, and the present subjunctive that has its stem
    for stem in ("teng veng pong salg hag dig traig caig oig valg conozc parezc crezc nazc ofrezc agradezc conduzc produzc "
                 "traduzc manteng obteng conteng supong propong consig sig qued").split():
        out |= {stem + e for e in "o a as an amos".split()}
    # The present of verbs whose stem changes: "piens-", with the endings of -ar or of -er and -ir
    for stem in ("piens cierr empiez comienz despiert sient calient encuentr cuent cuest muestr recuerd vuel sueñ prueb acuest "
                 "almuerz jueg nieg rieg gobiern recomiend confies atraviess tropiez").split():
        out |= {stem + e for e in "o a as an e es en".split()}
    for stem in ("quier pued entiend pierd enciend defiend extiend vuelv muev duel muerd devuelv resuelv envuelv lluev sient "
                 "prefier mient sugier conviert diviert hier duerm muer pid sirv repit vist").split():
        out |= {stem + e for e in "o e es en a as an".split()}
    out |= set("sigue sigues siguen consigue consigues consiguen elige eliges eligen elijo elija elijas elijan corrige corriges corrigen "
               "corrijo corrija río ríen ríes tiene tienes tienen viene vienes vienen mantiene mantienen obtiene contiene detiene conviene previene interviene "
               "digas dice dices dicen hace haces hacen pone pones ponen sale sales salen sabe sabes saben sepa sepas sepan sepamos "
               "quepo cabe caben trae traes traen cae caes caen oye oyes oyen oiga cree crees creen lee lees leen ve ves ven veo vea "
               "veas vean veamos doy das da dan dais demos di dio dimos dieron diera dieras dieran voy vas va van vamos vaya vayas "
               "vayan vayamos iba ibas iban soy eres es somos sois son sea seas sean seamos era eras eran he has ha hemos han haya "
               "hayas hayan hayamos vi vio vimos vieron viera huyo huye huyen haz pon ten dicho hecho puesto visto escrito "
               "abierto vuelto muerto roto cubierto frito dame dime dile dale dímelo dámelo hazlo ponlo tenlo tómalo juega juegan "
               "ría ríe huele huelen".split())
    return out


def regular_forms(verb):
    if verb.endswith("ar"):
        return {verb[:-2] + e for e in "o as a amos áis an é aste ó aron aba ando ado e es en aba abas ábamos aban ara aras aran asteis "
                                       "arais aseis ase aré ará arás aremos aréis arán aría arías arían éis emos".split()}
    return {verb[:-2] + e for e in "o es e emos imos en í iste ió ieron ía iendo ido a as an ías ían íamos iera ieras "
                                   "ieran iese isteis ierais ieseis éis ís áis amos".split()}


# Regular verbs that grammar cards like to use
EVERYDAY_VERBS = ("hablar trabajar estudiar mirar llegar llevar pasar tomar necesitar ayudar buscar comprar cocinar caminar "
                  "viajar esperar escuchar preguntar contestar ganar gastar gustar encantar interesar importar molestar preparar "
                  "terminar acabar dejar levantar llamar lavar casar mudar comer beber correr vender aprender comprender "
                  "responder prometer deber conocer parecer nacer crecer ofrecer vivir escribir recibir decidir subir abrir "
                  "permitir partir asistir").split()

es, en = words("spanish"), words("british-english", "american-english")
# The Spanish list has few verb forms and plurals: add regular ones so their endings are known.
forms = set()
for w in es:
    if w.endswith(("ar", "er", "ir")):
        forms |= regular_forms(w)
    elif w[-1] in "aeo":
        forms.add(w + "s")
    elif w[-1] in "dlnr":
        forms.add(w + "es")

# English names that are also Spanish words (Domingo) would only blur the difference.
caps = {w.strip().lower() for n in ("british-english", "american-english")
        for w in open("/usr/share/dict/" + n, encoding="utf-8") if w[0].isupper()}
small = {w.strip() for n in ("british-english", "american-english")
         for w in open("/usr/share/dict/" + n, encoding="utf-8") if w[0].islower()}
en -= (caps - small) & (es | forms)

count = [collections.Counter(), collections.Counter()]
for i, ws in enumerate((es | forms, en)):
    for w in ws:
        count[i].update(triples(w))
tot = [sum(c.values()) for c in count]
table = bytearray()
for b in range(BUCKETS):
    r = math.log((count[0][b] + 1) / (tot[0] + BUCKETS)) - math.log((count[1][b] + 1) / (tot[1] + BUCKETS))
    table += struct.pack("b", max(-127, min(127, round(r * 20))))

out = pathlib.Path(__file__).resolve().parent.parent / "helper/assets/words.bin"
# Most verb forms are only for the letter triples: listing them all would double the file.
plurals = {w for w in forms if w.endswith("s") and w[:-1] in es or w.endswith("es") and w[:-2] in es}
reflexives = {w + "se" for w in es if w.endswith(("ar", "er", "ir", "ír"))}
listed = reflexives | irregular_forms() | set().union(*map(regular_forms, EVERYDAY_VERBS))
# Everyday English words: "sea" is far more often the meaning of "el mar" than a form of "ser"
listed -= set("case cases comas come comes decide decides eras fries has lee lees llamas mire mires parse prepare prepares "
              "reverse sale sales sea seas van verse vine".split())
listed |= es | plurals
with open(out, "wb") as f:
    for ws in (listed, en):
        h = sorted({fnv(w) - (1 << 32 if fnv(w) >> 31 else 0) for w in ws})
        f.write(struct.pack(">i", len(h)) + struct.pack(">%di" % len(h), *h))
    f.write(table)
print(len(es), len(forms), len(en), out.stat().st_size)
