"""A pretend Cookidoo for the debug app: sign-in, the list, ticks, and items added, corrected or deleted.

    python3 fake/server.py    then build with: ./gradlew installDebug -Pfake

GET /state shows what "Cookidoo" has ticked, every write it received and which recipe pages were opened.
Add an item with "lost" in its name and it is stored, but the reply never comes.
"""

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlparse

RESOURCES = Path(__file__).resolve().parents[1] / "app/src/test/resources"
VOCABULARY = RESOURCES.parents[1] / "main/resources/ingredients.tsv"

TITLES = [
    "Pasta alla zucca",
    "Crema di fagioli",
    "Vellutata di piselli",
    "Risotto agli scampi",
    "Crostini al Gorgonzola",
    "Gamberi e calamari",
    "Tartufini al salmone",
]
# Photos of other recipes, on Cookidoo's public picture server. The last recipe has none, to see that too.
PICTURES = "https://assets.tmecosys.com/image/upload/{transformation}"
PHOTOS = [
    "E83B3F64-6E32-4A00-B8A3-C30DC7B13A0B/Derivates/34BC1541-B2F7-49CD-8F8E-26DF9122DC24",
    "5ddd7491-89d8-4b9e-88c3-470bef1a608b/Derivates/94f4e1d8-c79e-48db-96fb-da0bd918f654",
    "7382E7DC-5F7C-4DCB-BD4C-1B45FF30A75C/Derivates/c2e5cc86-90dd-4b20-9011-479a0d94a724",
    "D2A4A445-FD20-495B-ABEF-4784735731A5/Derivates/d983afd2-5958-4733-b7ee-bd31673185ab",
    "5a818441-fcb4-496c-850a-1cd535106819/Derivates/858a6019-a87a-4470-8390-11f2ad1c49c1",
    "8C00E002-1D74-4C2D-8E3B-1FF7237E0702/Derivates/7CA6F8CB-D4DF-46AA-A0EF-3BC0D146012E",
]
TYPED = [
    "Yogurt bianco",
    "Salmone affumicato",
    "Tonno (2 scatole)",
    "Pane",
    "Latte",
    "Mele",
    "Miele",
    "Carta igienica",
    "Riso per risotto 1 kg",
    "Biscotti",
    "Burro",
    "Zucca (500 g)",
]


LEARNED = {
    "454": {"title": "di Vermouth extra dry", "en": "vermouth, extra dry", "aisle": "9"},
    "135": {"title": "di brodo di pollame", "en": "poultry broth", "aisle": "16"},
}


def load_snapshot() -> dict:
    """The sample list from the tests, in Cookidoo's JSON shape."""
    recipes = [{"title": t, "recipeIngredientGroups": []} for t in TITLES]
    for recipe, photo in zip(recipes, PHOTOS):
        recipe["descriptiveAssets"] = [{"landscape": f"{PICTURES}/img/recipe/ras/Assets/{photo}"}]
    lines = (RESOURCES / "snapshot.tsv").read_text(encoding="utf-8").splitlines()
    for n, line in enumerate(lines):
        recipe, ref, value, unit_ref, unit, category, owned, name = line.split("\t")
        recipes[int(recipe)]["recipeIngredientGroups"].append(
            {
                "id": f"row{n}",
                "ingredient_ref": f"com.vorwerk.ingredients.Ingredient-rpf-{ref}",
                "ingredientNotation": name,
                "quantity": {"value": float(value)},
                "unit_ref": f"{unit_ref}-unit-rdpf3" if unit_ref else "",
                "unitNotation": unit,
                "shoppingCategory_ref": f"ShoppingCategory-rpf-{category}",
                "isOwned": owned == "1",
                "icon": f"{PICTURES}/icons/ingredient_icons/{ref}",
            }
        )
    # Not in the sample: more kinds of prawn, to see them nested.
    for ref, grams, name in (("3927", 250, "di gamberi crudi"), ("5846", 150, "di gamberi cotti, sgusciati")):
        row = next(r for r in recipes[5]["recipeIngredientGroups"] if r["ingredient_ref"].endswith("-3926"))
        recipes[5]["recipeIngredientGroups"].append(row | {
            "id": f"prawn{ref}", "ingredient_ref": f"com.vorwerk.ingredients.Ingredient-rpf-{ref}", "ingredientNotation": name,
            "quantity": {"value": grams}, "icon": f"{PICTURES}/icons/ingredient_icons/{ref}",
        })
    # Not in the app's table, or not in Italian there: the app learns these from the recipe's page.
    for ref, name in LEARNED.items():
        recipes[3]["recipeIngredientGroups"].append({
            "id": f"learned{ref}", "ingredient_ref": f"com.vorwerk.ingredients.Ingredient-rpf-{ref}", "ingredientNotation": name["title"],
            "quantity": {"value": 100}, "unit_ref": "11-unit-rdpf3", "unitNotation": "g", "isOwned": False,
            "shoppingCategory_ref": f"ShoppingCategory-rpf-{name['aisle']}", "icon": f"{PICTURES}/icons/ingredient_icons/{ref}",
        })
    typed = [{"id": f"typed{n}", "name": name, "isOwned": False} for n, name in enumerate(TYPED)]
    typed.append({"id": "typed-old", "name": "Banane", "isOwned": True})
    return {"recipes": recipes, "customerRecipes": [], "additionalItems": typed}


LIST = load_snapshot()
for n, recipe in enumerate(LIST["recipes"]):
    recipe |= {"id": f"r{n}", "language": "it"}
HEADER, *LINES = (line.split("\t") for line in VOCABULARY.read_text("utf-8").splitlines())
TABLE = {line[0]: dict(zip(HEADER, line)) for line in LINES}
WRITES: list[dict] = []
PAGES: list[str] = []


class Handler(BaseHTTPRequestHandler):
    def reply(self, body: object, status: int = 200) -> None:
        data = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def rows(self) -> dict[str, dict]:
        rows = [r for recipe in LIST["recipes"] for r in recipe["recipeIngredientGroups"]]
        return {r["id"]: r for r in rows + LIST["additionalItems"]}

    def signed_in(self) -> bool:
        return self.headers.get("Authorization") == "Bearer fake-access"

    def do_GET(self) -> None:
        url = urlparse(self.path)
        if url.path == "/authz-srv/authz":
            q = parse_qs(url.query)
            self.send_response(302)
            self.send_header("Location", f"{q['redirect_uri'][0]}?{urlencode({'code': 'fake', 'state': q['state'][0]})}")
            self.send_header("Content-Length", "0")
            self.end_headers()
        elif url.path == "/state":
            self.reply({"writes": WRITES, "pages": PAGES, "ticked": [i for i, r in self.rows().items() if r["isOwned"]]})
        elif url.path == "/shopping/de-AT":
            self.reply(LIST) if self.signed_in() else self.reply({}, 401)
        elif url.path.startswith("/recipes/recipe/de-AT/r"):
            rows = LIST["recipes"][int(url.path.rsplit("/r", 1)[1])]["recipeIngredientGroups"]
            found = []
            for ref in sorted({r["ingredient_ref"] for r in rows}):
                known = TABLE.get(ref.rsplit("-", 1)[1], {}) | LEARNED.get(ref.rsplit("-", 1)[1], {})
                found.append({
                    "id": ref, "title": known.get("title") or known["it"], "defaultTitle": known["en"],
                    "shoppingCategory_ref": f"com.vorwerk.categories.ShoppingCategory-rpf-{known['aisle']}",
                })
            PAGES.append(url.path)
            self.reply({"language": "it", "ingredients": found})
        else:
            self.reply({}, 404)

    def do_POST(self) -> None:
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        if self.path == "/token-srv/token":
            return self.reply({"access_token": "fake-access", "refresh_token": "fake-refresh", "expires_in": 43200})
        if self.path == "/shopping/de-AT/additional-items/add" and self.signed_in():
            names = json.loads(body)["itemsValue"]
            items = [{"id": f"typed-new{len(LIST['additionalItems']) + n}", "name": name, "isOwned": False} for n, name in enumerate(names)]
            LIST["additionalItems"] += items
            WRITES.append({"itemsValue": names})
            if any("lost" in name.lower() for name in names):
                self.close_connection = True
                return None
            return self.reply({"data": items})
        if self.path == "/shopping/de-AT/additional-items/edit" and self.signed_in():
            edits, rows = json.loads(body)["additionalItems"], self.rows()
            for item in edits:
                rows[item["id"]]["name"] = item["name"]
            WRITES.append({"edit": edits})
            return self.reply({"data": [rows[item["id"]] for item in edits]})
        if self.path == "/shopping/de-AT/additional-items/remove" and self.signed_in():
            gone = json.loads(body)["additionalItemIDs"]
            LIST["additionalItems"] = [item for item in LIST["additionalItems"] if item["id"] not in gone]
            WRITES.append({"remove": gone})
            return self.reply(None)
        key = {
            "/shopping/de-AT/owned-ingredients/ownership/edit": "ingredients",
            "/shopping/de-AT/additional-items/ownership/edit": "additionalItems",
        }.get(self.path)
        if key is None or not self.signed_in():
            return self.reply({}, 404 if key is None else 401)
        ticks = json.loads(body)[key]
        rows = self.rows()
        for tick in ticks:
            rows[tick["id"]].update(isOwned=tick["isOwned"], ownedTimestamp=tick["ownedTimestamp"])
        WRITES.append({key: ticks})
        self.reply({"data": [rows[t["id"]] for t in ticks]})

    def log_message(self, *args: object) -> None:
        pass


ThreadingHTTPServer(("127.0.0.1", 8099), Handler).serve_forever()
