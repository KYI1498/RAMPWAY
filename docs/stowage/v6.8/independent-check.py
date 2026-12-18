import csv, math
from pathlib import Path
from collections import defaultdict

root = Path(__file__).parent

def read(name):
    with (root / name).open(encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        rows = list(reader)
        assert all(None not in row for row in rows), name
        return rows

def key(row):
    return tuple(row[k] for k in ("height_policy", "scenario", "profile", "layout_id", "mode", "phase", "strategy", "objective", "cap_ratio"))

def check(condition, message):
    if not condition:
        raise AssertionError(message)

summaries, placements, legs = map(read, ("test-results.csv", "placement-results.csv", "leg-results.csv"))
cars, segments = defaultdict(list), defaultdict(list)
for row in placements: cars[key(row)].append(row)
for row in legs: segments[key(row)].append(row)
seen = set()
for summary in summaries:
    k = key(summary)
    check(k not in seen, (k, "duplicate")); seen.add(k)
    ps = cars[k]; check(len(ps) == int(summary["placed_count"]), (k, "count"))
    ids = sorted(int(p["vehicle_id"]) for p in ps)
    check(len(ids) == len(set(ids)) and "|".join(map(str, ids)) == summary["placed_ids"], (k, "IDs"))
    cap = float(summary["cap_ratio"]) * 175277
    weight = sum(float(p["kg"]) for p in ps)
    check(weight <= cap and abs(weight-float(summary["loaded_kg"])) < .0011, (k, "weight"))
    for i,p in enumerate(ps):
        x,z=float(p["x_mm"]),float(p["z_mm"]); w,l=float(p["width_mm"]),float(p["length_mm"])
        check(abs(x)+w/2 <= 6087.5-600 and z-l/2 >= 6600 and z+l/2 <= 38070, (k,"wall",p))
        check(float(p["height_mm"]) <= 4500, (k,"height"))
        if summary["height_policy"] == "STERN_3000" and z+l/2>19335 and z-l/2<38670:
            check(float(p["height_mm"])<=3000,(k,"stern height",p))
        if summary["layout_id"] != "OPEN":
            length = int(summary["layout_id"].split("L")[-1]); xmin,xmax,zmin,zmax=-1400,1400,38370-length-1000,38670
            overlap_x=x-w/2 < xmax and x+w/2 > xmin
            overlap_z=z-l/2 < zmax and z+l/2 > zmin
            check(not (overlap_x and overlap_z), (k,"obstacle",p))
            check(not overlap_x or z+l/2 <= zmin, (k,"straight lane",p))
        for q in ps[:i]:
            dx=abs(x-float(q["x_mm"]))-(w+float(q["width_mm"]))/2
            dz=abs(z-float(q["z_mm"]))-(l+float(q["length_mm"]))/2
            check(dx>=600 or dz>=600, (k,"vehicle gap",p,q))
            if p["lane"]==q["lane"]:
                check((z-float(q["z_mm"]))*(int(p["exit"])-int(q["exit"]))>=0, (k,"exit order"))
    computed=[]
    for seg in segments[k]:
        stop=int(seg["stop_order"]); active=[p for p in ps if int(p["board"])<=stop<int(p["exit"])]
        w=sum(float(p["kg"]) for p in active)
        mx=sum(float(p["kg"])*float(p["x_mm"])/1000 for p in active)
        mz=sum(float(p["kg"])*(float(p["z_mm"])-22335)/1000 for p in active)
        ex=0 if not w else mx*1000/w/6087.5; ez=0 if not w else mz*1000/w/16335
        E=math.hypot(ex,ez); Ew=E*w/175277
        check(len(active)==int(seg["active_count"]) and abs(w-float(seg["W_kg"]))<.0011 and abs(mx-float(seg["Mx_kgm"]))<.002 and abs(mz-float(seg["Mz_kgm"]))<.002 and abs(E-float(seg["E"]))<1e-9 and abs(Ew-float(seg["Ew"]))<1e-9,(k,"segment",seg))
        computed.append((E,Ew,abs(mx),abs(mz)))
    check(computed and abs(max(x[0] for x in computed)-float(summary["E_max"]))<1e-9 and abs(max(x[1] for x in computed)-float(summary["Ew_max"]))<1e-9 and abs(max(x[2] for x in computed)-float(summary["max_abs_Mx_kgm"]))<.002 and abs(max(x[3] for x in computed)-float(summary["max_abs_Mz_kgm"]))<.002,(k,"summary"))
    expected_area={"OPEN":345.38325,"CASING_L5000":329.42325,"CASING_L7000":323.82325}[summary["layout_id"]]
    check(abs(float(summary["geometric_area_m2"])-expected_area)<1e-8,(k,"area"))
check(set(cars)==seen and set(segments)==seen,"detail key mismatch")
print(f"PASS independent summaries={len(summaries)} placements={len(placements)} legs={len(legs)}; wall, height, obstacle, pair gap, exit order, cap, E/Ew and moments")
