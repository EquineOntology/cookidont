#!/usr/bin/env python3
"""Writes app/src/main/resources/ingredients.tsv: what ingredients are called in
English, German and Italian, and which aisle they are in, by Cookidoo's ingredient number.

Cookidoo publishes one standard English name per ingredient. For the other
languages this takes the wording its recipes use most, and translated.tsv fills
some of the gaps with names that are not Cookidoo's. Austrian and Swiss German
names come from recipes that are published there but not in Germany; they are
left empty where they are the same as the German one.

It reads public pages only, slowly, and keeps them in the given folder:
python3 tools/vocabulary.py CACHE

To look up only the aisles that are missing, and leave the names alone:
python3 tools/vocabulary.py CACHE --aisles
"""
import collections
import json
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request

SITE = "https://cookidoo.at"
TARGET = pathlib.Path(__file__).parent.parent / "app/src/main/resources/ingredients.tsv"
TRANSLATED = pathlib.Path(__file__).parent / "translated.tsv"
# Column of the table: which recipes to count, and how many of them have to use a
# wording before it is looked up. The first two letters are the language.
SOURCES = {
    "de": ("language:de", 10),
    "de_at": ("language:de AND countries:at AND NOT countries:de", 5),
    "de_ch": ("language:de AND countries:ch AND NOT countries:de", 5),
    "it": ("language:it", 10),
}
# Where the usual wording is not what you would write on a shopping list.
OVERRIDES = {
    "14": {"en": "milk"},
    "55": {"en": "egg", "de": "Eier", "it": "uova"},
    "352": {"en": "garlic", "de": "Knoblauch", "it": "aglio"},
    "638468": {"it": "brodo di anatra"},
    "620": {"de": "saure Sahne", "de_at": "Sauerrahm", "de_ch": "Sauerrahm"},
    "624": {"de": "Wurst"},
    "1613": {"en": "scampi, raw, unpeeled"},  # Cookidoo says Norway lobster, but no English recipe does
    "1962": {"de": "Sahne, mind. 30% Fett", "de_at": "Schlagobers, mind. 30% Fett", "de_ch": "Rahm, mind. 30% Fett"},
    "1963": {"de": "Kochsahne", "de_at": "Kochobers", "de_ch": "Halbrahm"},
    "1966": {"de": "Sahne, 35% Fett", "de_at": "Schlagobers, 35% Fett", "de_ch": "Vollrahm"},
    "2860": {"de": "Penne"},
}
# Where a region's usual wording is only pickier, not another word: "Bio-Zitrone".
SAME_EVERYWHERE = ["32", "59", "316", "329"]


def get(url, body=None, headers={}):
    request = urllib.request.Request(url, body and json.dumps(body).encode(), headers)
    with urllib.request.urlopen(request, timeout=30) as reply:
        return reply.read().decode()


def searcher():
    """Searches like the site's own search page, with the visitor key it hands out."""
    page = re.search(r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', get(f"{SITE}/search/de-AT"), re.S)
    props = json.loads(page[1])["props"]["pageProps"]
    app, key = props["algoliaAppId"], props["algoliaApiKeyData"]["apiKey"]

    def search(filters, **options):
        request = {"indexName": "recipes-production", "query": "", "filters": filters, **options}
        reply = get(f"https://{app}-dsn.algolia.net/1/indexes/*/queries", {"requests": [request]},
                    {"x-algolia-application-id": app, "x-algolia-api-key": key, "Content-Type": "application/json"})
        time.sleep(0.05)
        return json.loads(reply)["results"][0]

    return search


def count_wordings(search, recipes):
    """How many recipes use each wording. By category, as one answer holds at most 1000."""
    def facet(name, extra=""):
        found = search(recipes + extra, hitsPerPage=0, facets=[name], maxValuesPerFacet=1000)
        return found["facets"].get(name, {})

    counts = {}
    for category in facet("ingredientCategories"):
        for wording, n in facet("ingredients.title", f' AND ingredientCategories:"{category}"').items():
            counts[wording] = max(counts.get(wording, 0), n)
    return counts | facet("ingredients.title")


def read_recipe(cache, recipe):
    file = cache / f"{recipe}.json"
    if not file.exists():
        try:
            page = json.loads(get(f"{SITE}/recipes/recipe/de-AT/{recipe}", headers={"Accept": "application/json"}))
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                raise
            return None
        time.sleep(0.3)
        rows = [(x["id"].split("-")[-1], x.get("title"), x.get("defaultTitle"), (x.get("shoppingCategory_ref") or "").split("-")[-1])
                for x in page["ingredients"]]
        file.write_text(json.dumps({"lang": page["language"], "ing": rows}, ensure_ascii=False))
    return json.loads(file.read_text())


def collect(search, cache, recipes, least, counts):
    """Rare wordings first: their recipes cover the common ones too."""
    files = [json.loads(f.read_text()) for f in cache.glob("r*.json")]
    seen = {row[1] for recipe in files for row in recipe["ing"]}
    for wording, n in sorted(counts.items(), key=lambda x: x[1]):
        if n < least or wording in seen or '"' in wording or "\\" in wording:
            continue
        for hit in search(f'{recipes} AND ingredients.title:"{wording}"', hitsPerPage=1)["hits"]:
            seen |= {row[1] for row in (read_recipe(cache, hit["objectID"]) or {"ing": []})["ing"]}


def plain(wording, language):
    return re.sub(r"^(di |d['’]\s*)", "", wording.strip(), flags=re.I) if language == "it" else wording.strip()


def choose(cache, counts):
    """Per ingredient, the wording used most, or for a region also at least a few times."""
    english, meanings = {}, collections.defaultdict(lambda: collections.defaultdict(collections.Counter))
    for file in cache.glob("r*.json"):
        recipe = json.loads(file.read_text())
        for ref, title, default, _ in recipe["ing"]:
            if ref.isdigit() and title and default:
                english[ref] = default
                meanings[recipe["lang"]][plain(title, recipe["lang"])][ref] += 1
    names = {ref: {"en": name} for ref, name in english.items()}
    rare = {}
    for column in SOURCES:
        language = column[:2]
        used = collections.Counter()
        if column == language:
            for wording, refs in meanings[language].items():
                for ref, n in refs.items():
                    rare.setdefault((ref, language), collections.Counter())[wording] += n
        for wording, n in counts[column].items():
            used[plain(wording, language)] += n
        # Without what only the regions say, the main column is the language of the main country.
        for region in SOURCES:
            if region.startswith(f"{column}_"):
                for wording, n in counts[region].items():
                    used[plain(wording, language)] -= n
        best = {}
        for wording, refs in meanings[language].items():
            for ref, n in refs.items():
                # How often the wording is used, times how often it means this ingredient.
                score = (used[wording] * n / refs.total(), -len(wording), wording)
                best[ref] = max(best.get(ref, score), score)
        for ref, (score, _, wording) in best.items():
            if score >= (1 if column == language else 3):
                names[ref][column] = wording
    for line in TRANSLATED.read_text().splitlines()[1:]:
        ref, language, name = line.split("\t")
        if ref in names:
            names[ref].setdefault(language, name)
    # Better a wording seen once, or only in one country, than English.
    for (ref, language), wordings in rare.items():
        names[ref].setdefault(language, wordings.most_common(1)[0][0])
    for ref in [*OVERRIDES, *SAME_EVERYWHERE]:
        main = {column: name for column, name in names[ref].items() if "_" not in column}
        names[ref] = main | OVERRIDES.get(ref, {})
    for name in names.values():
        for column in [c for c in name if "_" in c]:
            if name[column[:2]].split(",")[0].lower() == name[column].split(",")[0].lower():
                del name[column]
    return names


def find_aisles(search, cache, names):
    """From the recipes already read, then from one recipe for each ingredient still missing."""
    aisles = {}

    def learn(recipe):
        aisles.update({row[0]: row[3] for row in recipe["ing"] if row[3]})

    for file in cache.glob("r*.json"):
        learn(json.loads(file.read_text()))
    # Few recipes use the later ones, and those recipes cover many of the others.
    for ref in sorted(names, key=int, reverse=True):
        for column, (recipes, _) in SOURCES.items():
            wording = names[ref].get(column)
            if ref in aisles or not wording or '"' in wording:
                continue
            # Italian recipes say "di latte"; the search finds either only if asked for both.
            wordings = [wording, f"di {wording}", f"d'{wording}"] if column == "it" else [wording]
            either = " OR ".join(f'ingredients.title:"{w}"' for w in wordings)
            for hit in search(f"{recipes} AND ({either})", hitsPerPage=2)["hits"]:
                if ref not in aisles:
                    learn(read_recipe(cache, hit["objectID"]) or {"ing": []})
    return {ref: aisles[ref] for ref in names if ref in aisles}


def write(names, aisles):
    columns = ["en", *SOURCES]
    lines = ["\t".join(["ref", *columns, "aisle"])]
    for ref in sorted(names, key=int):
        lines.append("\t".join([ref, *(names[ref].get(c, "").replace("\t", " ") for c in columns), aisles.get(ref, "")]))
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text("\n".join(lines) + "\n")
    print(len(names), "ingredients;", *(f"{c}: {sum(c in n for n in names.values())}" for c in columns), f"aisle: {len(aisles)}")


def main():
    cache = pathlib.Path(sys.argv[1])
    cache.mkdir(parents=True, exist_ok=True)
    if "--aisles" in sys.argv:
        header, *lines = (line.split("\t") for line in TARGET.read_text().splitlines())
        table = {line[0]: {c: v for c, v in zip(header[1:], line[1:]) if v} for line in lines}
        known = {ref: row.pop("aisle") for ref, row in table.items() if "aisle" in row}
        missing = {ref: row for ref, row in table.items() if ref not in known}
        return write(table, known | find_aisles(searcher(), cache, missing))
    saved = cache / "counts.json"
    if not saved.exists():
        search = searcher()
        counts = {column: count_wordings(search, recipes) for column, (recipes, _) in SOURCES.items()}
        for column, (recipes, least) in SOURCES.items():
            collect(search, cache, recipes, least, counts[column])
        saved.write_text(json.dumps(counts, ensure_ascii=False))
    names = choose(cache, json.loads(saved.read_text()))
    write(names, find_aisles(searcher(), cache, names))


if __name__ == "__main__":
    main()
