"""A pretend Cookidoo for the debug app: sign-in, the list, and ticks.

    python3 fake/server.py    then build with: ./gradlew installDebug -Pfake

GET /state shows what "Cookidoo" has ticked and every write it received.
"""

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlparse

RESOURCES = Path(__file__).resolve().parents[1] / "app/src/test/resources"

TITLES = [
    "Penne integrali alla crema di zucca e pistacchi",
    "Crema di fagioli cannellini con polpettine di spinaci",
    "Vellutata di piselli con polpettine di ricotta",
    "Risotto cremoso della Vigilia",
    "Crostini integrali con crema di Gorgonzola e champagne",
    "Gamberi e calamari speziati",
    "Tartufini salati",
]
TYPED = [
    "Fiocchi di avena", "Salmone affumicato", "Carne macinata mista (300/400 g)", "Prosciutto cotto",
    "Latte", "Frutta", "Filadelfia", "Tilsiter", "Risoncarnaroli o per risotto 400g",
    "Tagliatelle n16 barilla", "Speck", "Zucca (500 g)",
]


def load_snapshot() -> dict:
    """A real list from December 2026, rebuilt in Cookidoo's JSON shape."""
    recipes = [{"title": t, "recipeIngredientGroups": []} for t in TITLES]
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
            }
        )
    typed = [{"id": f"typed{n}", "name": name, "isOwned": False} for n, name in enumerate(TYPED)]
    typed.append({"id": "typed-old", "name": "Banane", "isOwned": True})
    return {"recipes": recipes, "customerRecipes": [], "additionalItems": typed}


LIST = load_snapshot()
for n, recipe in enumerate(LIST["recipes"]):
    recipe["id"] = f"r{n}"
NAMES = dict(
    line.split("\t")
    for line in (RESOURCES / "names.tsv").read_text("utf-8").splitlines()
)
WRITES: list[dict] = []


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
            self.reply({"writes": WRITES, "ticked": [i for i, r in self.rows().items() if r["isOwned"]]})
        elif url.path == "/shopping/de-AT":
            self.reply(LIST) if self.signed_in() else self.reply({}, 401)
        elif url.path.startswith("/recipes/recipe/de-AT/r"):
            rows = LIST["recipes"][int(url.path.rsplit("/r", 1)[1])]["recipeIngredientGroups"]
            refs = {r["ingredient_ref"] for r in rows}
            self.reply({"ingredients": [{"id": r, "defaultTitle": NAMES[r.rsplit("-", 1)[1]]} for r in sorted(refs)]})
        else:
            self.reply({}, 404)

    def do_POST(self) -> None:
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        if self.path == "/token-srv/token":
            return self.reply({"access_token": "fake-access", "refresh_token": "fake-refresh", "expires_in": 43200})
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
