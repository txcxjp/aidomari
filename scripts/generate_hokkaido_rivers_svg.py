import osmium, re, sys, math
from shapely.geometry import LineString, MultiLineString, Point
from shapely.ops import linemerge
sys.path.append("/home/txjp/dev/aidomari/scripts")
from mercator_projection import gps_to_svg
from fast_polygon import load_gsi_polygon

PBF_PATH = "/home/txjp/.gemini/antigravity-cli/brain/0123cff7-8778-4488-9772-5f0d65d96e1f/scratch/hokkaido-latest.osm.pbf"

ESSENTIAL_RIVERS = {
    "天塩川", "サロベツ川", "尻別川", "朱太川", "遊楽部川", "長万部川", "積丹川",
    "張碓川", "海別川", "斜里川", "大椴子川", "民安川", "三毛別川", "古丹別川",
    "小平蘂川", "暑寒別川", "信砂川", "留萌川", "遠別川", "羽幌川", "余市川", "昆布川",
    "厚田川", "幌内川", "声問川", "猿払川", "頓別川", "朝里川", "落部川", "濁川",
    "亀田川", "松倉川", "渚滑川", "湧別川", "常呂川", "網走川", "佐呂間別川",
    "石狩川", "豊平川", "十勝川", "釧路川", "沙流川", "鵡川", "後志利別川", "利別川",
}

def rdp(points, epsilon):
    if len(points) < 3:
        return points
    start, end = points[0], points[-1]
    dx, dy = end[0] - start[0], end[1] - start[1]
    dist_sq = dx * dx + dy * dy
    max_d, index = 0.0, 0
    for i in range(1, len(points) - 1):
        p = points[i]
        d = ((p[0] - start[0]) ** 2 + (p[1] - start[1]) ** 2) if dist_sq == 0 else (
            (p[0] - (start[0] + max(0.0, min(1.0, ((p[0] - start[0]) * dx + (p[1] - start[1]) * dy) / dist_sq)) * dx)) ** 2
            + (p[1] - (start[1] + max(0.0, min(1.0, ((p[0] - start[0]) * dx + (p[1] - start[1]) * dy) / dist_sq)) * dy)) ** 2
        )
        if d > max_d:
            max_d, index = d, i
    if max_d > epsilon * epsilon:
        return rdp(points[: index + 1], epsilon)[:-1] + rdp(points[index:], epsilon)
    return [start, end]

class H(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.by_name = {}
    def way(self, w):
        ww = w.tags.get("waterway", "")
        if ww not in ("river", "stream"):
            return
        name = w.tags.get("name", "")
        if not name:
            return
        if ww == "stream" and name not in ESSENTIAL_RIVERS:
            return
        coords = [(n.lon, n.lat) for n in w.nodes if n.location.valid()]
        if len(coords) >= 2:
            self.by_name.setdefault(name, []).append(LineString(coords))

h = H()
h.apply_file(PBF_PATH, locations=True)
mainland = load_gsi_polygon()

def extend_mouth_if_near_coast(svg_pts):
    """If either endpoint is inside land and within 0.8 SVG px of coastline, extend outward 0.9px to flush with sea."""
    pts = list(svg_pts)
    if len(pts) < 2:
        return pts
    for idx_end, idx_prev, at_start in [(0, 1, True), (-1, -2, False)]:
        x, y = pts[idx_end]
        if mainland.contains(x, y):
            d = mainland.dist_to_border(x, y)
            if d < 0.85:
                vx = x - pts[idx_prev][0]
                vy = y - pts[idx_prev][1]
                vl = math.hypot(vx, vy)
                if vl > 1e-6:
                    ext = (x + (vx / vl) * (d + 0.35), y + (vy / vl) * (d + 0.35))
                    if at_start:
                        pts.insert(0, ext)
                    else:
                        pts.append(ext)
    return pts

subpaths = []
for name, ways in sorted(h.by_name.items()):
    total_len = sum(w.length for w in ways)
    if name not in ESSENTIAL_RIVERS and total_len < 0.25:
        continue
    merged = linemerge(ways)
    lines = list(merged.geoms) if isinstance(merged, MultiLineString) else [merged]
    min_seg = 0.005 if name in ESSENTIAL_RIVERS else 0.04
    for ls in lines:
        if ls.length < min_seg:
            continue
        simp = rdp(list(ls.coords), 0.0018)
        if len(simp) >= 2:
            svg_pts = extend_mouth_if_near_coast([gps_to_svg(lon, lat) for lon, lat in simp])
            sp = "M " + " L ".join(f"{x:.2f},{y:.2f}" for x, y in svg_pts)
            subpaths.append(sp)

# Balance into 2 parts
p1, p2 = [], []
l1 = l2 = 0
for sp in subpaths:
    if l1 <= l2:
        p1.append(sp); l1 += len(sp) + 1
    else:
        p2.append(sp); l2 += len(sp) + 1

s1, s2 = " ".join(p1), " ".join(p2)
print(f"Rivers: {len(subpaths)} subpaths | Part1={len(s1)} chars | Part2={len(s2)} chars | Total={len(s1)+len(s2)} chars")
with open("/home/txjp/.gemini/antigravity-cli/brain/bdd9857b-8b33-4cb1-a85a-00ab8daa0907/scratch/rivers_parts.txt", "w") as f:
    f.write(s1 + "\n###SPLIT###\n" + s2)
