import csv,math
from pathlib import Path
from collections import defaultdict,Counter
root=Path(__file__).parent

def read(name):
 with (root/name).open(encoding='utf-8-sig',newline='') as f:
  r=csv.DictReader(f);rows=list(r)
  assert all(None not in row for row in rows),name
  return rows

def key(x):return tuple(x[k] for k in ('layout_id','profile','scenario','phase','objective'))
def check(v,msg):
 if not v:raise AssertionError(msg)

summaries,vehicles,lanes,legs=(read(x) for x in ('test-results.csv','placement-results.csv','lane-results.csv','leg-results.csv'))
layout={x['layout_id']:x for x in read('layout-geometry.csv')};groups=defaultdict(list);laneMap=defaultdict(dict);segmentMap=defaultdict(list)
for v in vehicles:groups[key(v)].append(v)
for lane in lanes:laneMap[key(lane)][int(lane['lane'])]=lane
for seg in legs:segmentMap[key(seg)].append(seg)
verified=0
for row in summaries:
 k=key(row);ps=groups[k]; cfg=layout[row['layout_id']]; width=float(cfg['width_mm']);length=float(cfg['length_mm']);target=(length+6000)/2;xn=width/2;zn=(length-6000)/2
 check(abs(float(row['target_z_mm'])-target)<1e-8 if row['geometry_status']=='PASS' else True,(k,'target'))
 if row['geometry_status']!='PASS':
  check(row['overall_success']=='false' and row['balance_comparable']=='false' and not ps,(k,'false fixed success'));continue
 check(len(ps)==int(row['placed_count']),(k,'count'));idset=sorted(int(x['vehicle_id']) for x in ps)
 check(len(idset)==len(set(idset)) and '|'.join(map(str,idset))==row['placed_ids'],(k,'IDs'))
 check(sum(float(p['kg']) for p in ps)<=175277 and abs(sum(float(p['kg']) for p in ps)-float(row['loaded_kg']))<.002,(k,'weight'))
 counts=Counter(p['type'] for p in ps);medium=counts['TRUCK_5T']+counts['TRACK'];heavy=sum(counts[t] for t in ('BUS','TRUCK_18T','TRUCK_25T','PUMP','DUMP','EXCAVATOR','TRAILER'));tanker=counts['TANKER_20KL'];mixer=counts['MIXER']
 check(medium<=12 and mixer<=4 and tanker<=3 and (heavy==0 or heavy+tanker<=2),(k,'group'))
 for i,p in enumerate(ps):
  x,z,w,l,h=map(float,(p['x_mm'],p['z_mm'],p['width_mm'],p['length_mm'],p['height_mm']));lane=laneMap[k][int(p['lane'])]
  check(abs(x-float(lane['x_mm']))<1e-6 and w<=float(lane['width_mm']),(k,'lane'))
  check(abs(x)+w/2<=width/2-600 and z-l/2>=6600 and z+l/2<=length-600 and h<=4500,(k,'wall/height',p))
  if row['layout_id']!='DECK_B_HEIGHT_OFF' and z+l/2>length/2 and z-l/2<length:check(h<=3000,(k,'covered',p))
  xover=x-w/2<1400 and x+w/2>-1400; obstacleFront=length-300-7000-1000
  check(not(xover and z+l/2>obstacleFront),(k,'casing/straight access',p))
  for v in ps[:i]:
   dx=abs(x-float(v['x_mm']))-(w+float(v['width_mm']))/2;dz=abs(z-float(v['z_mm']))-(l+float(v['length_mm']))/2
   check(dx>=600 or dz>=600,(k,'vehicle clearance',p,v))
   if p['lane']==v['lane']:check((z-float(v['z_mm']))*(int(p['exit'])-int(v['exit']))>=0,(k,'exit order'))
 computed=[]
 for seg in segmentMap[k]:
  stop=int(seg['stop_order']);active=[p for p in ps if int(p['board'])<=stop<int(p['exit'])];w=sum(float(p['kg']) for p in active)
  mx=sum(float(p['kg'])*float(p['x_mm'])/1000 for p in active);mz=sum(float(p['kg'])*(float(p['z_mm'])-target)/1000 for p in active)
  E=math.hypot(mx*1000/w/xn,mz*1000/w/zn) if w else 0;Ew=E*w/175277
  check(len(active)==int(seg['active_count']) and abs(w-float(seg['W_kg']))<.002 and abs(mx-float(seg['Mx_kgm']))<.002 and abs(mz-float(seg['Mz_kgm']))<.002 and abs(E-float(seg['E']))<1e-9 and abs(Ew-float(seg['Ew']))<1e-9,(k,'segment',seg))
  check(float(seg['target_z_mm'])==target and float(seg['x_norm_mm'])==xn and float(seg['z_norm_mm'])==zn and float(seg['reference_weight_kg'])==175277,(k,'normalization'))
  computed.append((E,Ew,abs(mx),abs(mz)))
 check(computed and abs(max(x[0] for x in computed)-float(row['E_max']))<1e-9 and abs(max(x[1] for x in computed)-float(row['Ew_max']))<1e-9 and abs(max(x[2] for x in computed)-float(row['max_abs_Mx_kgm']))<.002 and abs(max(x[3] for x in computed)-float(row['max_abs_Mz_kgm']))<.002,(k,'summary'))
 if row['phase']=='FIXED_SET':check(row['fixed_set_status']=='FULL_SET_PASS' and row['overall_success']=='true' and row['balance_comparable']=='true' and len(ps)==int(row['input_count']),(k,'fixed contract'))
 verified+=1
for row in read('fixed-set-validation.csv'):
 if row['fixed_set_status']!='FULL_SET_PASS':check(row['overall_success']=='false' and row['balance_comparable']=='false',(row,'fixed failure'))
print(f'PASS independent valid layouts={verified}, missing full-set={len(summaries)-verified}, vehicles={len(vehicles)}, legs={len(legs)}; dynamic balance, groups, walls, height, casing, exit order, fixed IDs')
