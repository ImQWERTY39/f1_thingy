import os, re, json, html, sys, datetime as dt, urllib.request

BASE = "https://www.formula1.com"
OUT = "app/src/main/assets/schedule.json"
NAMES = {"Practice 1": "FP1", "Practice 2": "FP2", "Practice 3": "FP3",
         "Sprint Qualifying": "SQ", "Sprint": "Sprint", "Qualifying": "Quali", "Race": "Race"}
MONTHS = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split()
ROW = re.compile(r"\b(\d{1,2}) ?(%s) ?(Practice [123]|Sprint Qualifying|Sprint|Qualifying|Race) ?"
                 r"(\d\d:\d\d)(?: ?- ?(\d\d:\d\d))?" % "|".join(MONTHS))

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (personal countdown widget)"})
    return urllib.request.urlopen(req, timeout=30).read().decode("utf-8")

def utc(value):
    d = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    if d.tzinfo is None:
        d = d.replace(tzinfo=dt.timezone.utc)
    return d.astimezone(dt.timezone.utc)

def entry(name, start, end):
    fmt = "%Y-%m-%dT%H:%M:%SZ"
    return {"name": name, "start": start.strftime(fmt), "end": end.strftime(fmt)}

def walk(node):
    if isinstance(node, dict):
        yield node
        node = list(node.values())
    if isinstance(node, list):
        for child in node:
            yield from walk(child)

def sessions(page, year):
    found = {}
    visible = re.sub(r"(?s)<(script|style)\b.*?</\1>", " ", page)
    text = " ".join(html.unescape(re.sub(r"<[^>]+>", " ", visible)).split())
    for day, month, name, start, end in ROW.findall(text):
        def at(t):
            h, m = map(int, t.split(":"))
            return dt.datetime(year, MONTHS.index(month) + 1, int(day), h, m, tzinfo=dt.timezone.utc)
        a = at(start)
        b = at(end) if end else a + dt.timedelta(hours=2)
        if b < a:
            b += dt.timedelta(days=1)
        found.setdefault(NAMES[name], entry(NAMES[name], a, b))
    # Structured data (JSON-LD) wins over the visible text where both exist
    for block in re.findall(r'(?s)<script[^>]*application/ld\+json[^>]*>(.*?)</script>', page):
        try:
            data = json.loads(block)
        except ValueError:
            continue
        for node in walk(data):
            name = NAMES.get(str(node.get("name", "")).split(" - ")[0].strip())
            if name and node.get("startDate"):
                a = utc(node["startDate"])
                b = utc(node["endDate"]) if node.get("endDate") else a + dt.timedelta(hours=2)
                found[name] = entry(name, a, b)
    return sorted(found.values(), key=lambda s: s["start"]), text

def season(year):
    index = get(f"{BASE}/en/racing/{year}")
    slugs = [s for s in dict.fromkeys(re.findall(rf"/en/racing/{year}/([a-z0-9-]+)", index)) if "testing" not in s]
    print(year, "race pages found:", len(slugs))
    races, shown = [], False
    for slug in slugs:
        url = f"{BASE}/en/racing/{year}/{slug}"
        try:
            page = get(url)
            found, text = sessions(page, year)
        except Exception as e:
            print("failed:", url, e)
            continue
        if not any(s["name"] == "Race" for s in found):
            print("no sessions:", url)
            if not shown:
                i = max(text.find("Practice"), 0)
                print("DEBUG", len(page), "chars:", text[max(i - 200, 0):i + 500])
                shown = True
            continue
        title = re.search(r"<title[^>]*>(.*?)</title>", page, re.S)
        name = html.unescape(title.group(1)).split(f" {year}")[0].strip() if title else slug.title()
        races.append({"name": name, "url": url, "sessions": found})
    return races

if __name__ == "__main__":
    today = dt.date.today()
    # The season is over by mid-December, so skip it
    years = [today.year + 1] if (today.month, today.day) > (12, 15) else [today.year, today.year + 1]
    new = []
    for y in years:
        try:
            new += season(y)
        except Exception as e:
            print(y, "failed:", e)
    if not new:
        sys.exit("No races parsed, keeping the old file")
    # Merge with the old file, so a page that fails or drops its times keeps its last data
    try:
        with open(OUT) as f:
            merged = {r["url"]: r for r in json.load(f)}
    except (OSError, ValueError):
        merged = {}
    merged.update({r["url"]: r for r in new})
    out = sorted(merged.values(), key=lambda r: r["sessions"][0]["start"])
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w") as f:
        json.dump(out, f, indent=1)
    print("saved", len(out), "races,", len(new), "freshly scraped")
