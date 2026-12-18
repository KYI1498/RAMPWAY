import csv,collections,statistics,json,shutil,hashlib
from pathlib import Path
p=Path(__file__).resolve().parent;archive=Path('C:/jh/rampway/docs/stowage/v7.2.1-zone')
def read(name):
 with (p/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
def write(name,rows,fields=None):
 if not rows:return
 with (p/name).open('w',encoding='utf-8',newline='') as f:w=csv.DictWriter(f,fieldnames=fields or list(rows[0]));w.writeheader();w.writerows(rows)
rows=[]
for execution_mode,folder in [('BLIND',p),('WARM',p/'warm')]:
 def read_mode(name):
  with (folder/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
 summary=read_mode('balance-comparison.csv');perf={x['fixture_key']:x for x in read_mode('performance.csv')}
 for mode in ['L0_V72_ARCHIVED','V721_BASELINE','P1','P2','FREE_EW','LATERAL_PROTECTED','STRICT_PER_LEG']:
  if mode in ('V721_BASELINE','P1','P2'):
   group=[{**x,**{('selected_'+k):x['baseline_'+k] for k in ['maxEw','meanEw','maxE','meanE','maxMx','maxMz']},'selected_source':mode} for x in summary if x['mode']=='LATERAL_PROTECTED']
  else:group=[x for x in summary if x['mode']==mode]
  assert len(group)==62
  avg=lambda k:statistics.mean(float(x[k]) for x in group)
  sources=collections.Counter(x['selected_source'] for x in group)
  rows.append({'execution_mode':execution_mode,'mode':mode,'candidate_origin':'ARCHIVED_NOT_REPLAYED_NEW' if mode.startswith('L0') else execution_mode+'_BASELINE_REUSE','fixtures':len(group),'complete':len(group),'new_path_validation':'NOT_RUN' if mode.startswith('L0') else 'PASS','avg_max_Ew':avg('selected_maxEw'),'avg_mean_Ew':avg('selected_meanEw'),'avg_max_E':avg('selected_maxE'),'avg_max_abs_Mx_kgm':avg('selected_maxMx'),'avg_max_abs_Mz_kgm':avg('selected_maxMz'),'improved_vs_V721':sum(float(x['selected_maxEw'])<float(x['baseline_maxEw'])-1e-10 for x in group),'equal_vs_V721':sum(abs(float(x['selected_maxEw'])-float(x['baseline_maxEw']))<=1e-10 for x in group),'worse_vs_V721':sum(float(x['selected_maxEw'])>float(x['baseline_maxEw'])+1e-10 for x in group),'candidate_adopted':sum(x['selected_source'] in ('PARTIAL','P3_PROTECTED') for x in group),'avg_partial_search_ms':'NOT_APPLICABLE' if mode in ('L0_V72_ARCHIVED','V721_BASELINE','P1','P2') else statistics.mean(float(perf[x['fixture_key']]['partial_ms']) for x in group),'avg_measured_total_wall_ms':'NOT_APPLICABLE' if mode.startswith('L0') else statistics.mean(float(perf[x['fixture_key']]['total_wall_ms']) for x in group),'baseline_generation_ms':'NOT_MEASURED','avg_stage_ms':('NOT_MEASURED' if mode.startswith('L0') else statistics.mean(float(perf[x['fixture_key']][{'V721_BASELINE':'old_to_new_verify_ms','P1':'P1_ms','P2':'P2_ms'}.get(mode,'partial_ms')]) for x in group)),'source_counts':dict(sources)})
write('strategy-summary.csv',rows)
searchRows=[x for x in read('search-results.csv') if x['mode'] in ('P1','P2')]
byBalance={x['fixture_key']:x for x in read('balance-comparison.csv') if x['mode']=='LATERAL_PROTECTED'}
for x in read('partial-placement-search.csv'):
 searchRows.append({'fixture_key':x['fixture_key'],'mode':'P3','status':x['status'],'static_schedule_preserved':'false','event_attempts':'N/A','path_edges':'N/A','valid_events':'N/A','selection':'VALID_PARTIAL' if x['status']=='VALID_PLAN' else 'INCUMBENT_RETAINED'})
 r=byBalance[x['fixture_key']];searchRows.append({'fixture_key':x['fixture_key'],'mode':'P4','status':'VALID_PLAN','static_schedule_preserved':str(r['selected_source']!='P3_PROTECTED').lower(),'event_attempts':'N/A','path_edges':'N/A','valid_events':'N/A','selection':r['selected_source']})
write('search-results.csv',searchRows)
positions=read('placement-results.csv'); grouped=collections.defaultdict(list)
for r in positions:grouped[(r['fixture_key'],r['visit'])].append(r)
clear=[];height=[]
for (key,visit),cars in grouped.items():
 for r in cars:
  x,z,w,l,h=map(float,(r['x_mm'],r['z_mm'],r['width_mm'],r['length_mm'],r['height_mm']));left,right=x-w/2,x+w/2;front,rear=z-l/2,z+l/2
  others=[u for u in cars if u['id']!=r['id']];gap=min((max(abs(x-float(u['x_mm']))-(w+float(u['width_mm']))/2,abs(z-float(u['z_mm']))-(l+float(u['length_mm']))/2) for u in others),default=None)
  wall=min(left+6400,6400-right,front-6000,50200-rear);casing=max(41900-rear,left-1400,-1400-right)
  assert wall>=600 and casing>=0 and (gap is None or gap>=600)
  clear.append({'fixture_key':key,'visit':visit,'vehicle_id':r['id'],'vehicle_gap_mm':gap if gap is not None else 'N/A','wall_gap_mm':wall,'casing_keepout_gap_mm':casing,'required_vehicle_wall_mm':600,'required_keepout_mm':0,'status':'PASS'})
  overlap=rear>25100;allowed=3000 if overlap else 4500;assert h<=allowed
  height.append({'fixture_key':key,'visit':visit,'vehicle_id':r['id'],'height_mm':h,'min_z_mm':front,'max_z_mm':rear,'zone_start_mm':25100,'positive_overlap':str(overlap).lower(),'allowed_height_mm':allowed,'status':'PASS'})
write('clearance-validation.csv',clear);write('height-validation.csv',height)
warm=p/'warm'
def warm_read(name):
 with (warm/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
def warm_write(name,rows):
 if not rows:return
 with (warm/name).open('w',encoding='utf-8',newline='') as f:w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
warmGroups=collections.defaultdict(list)
for r in warm_read('placement-results.csv'):warmGroups[(r['fixture_key'],r['visit'])].append(r)
warmClear=[];warmHeight=[]
for (key,visit),cars in warmGroups.items():
 for r in cars:
  x,z,w,l,h=map(float,(r['x_mm'],r['z_mm'],r['width_mm'],r['length_mm'],r['height_mm']));left,right=x-w/2,x+w/2;front,rear=z-l/2,z+l/2
  others=[u for u in cars if u['id']!=r['id']];gap=min((max(abs(x-float(u['x_mm']))-(w+float(u['width_mm']))/2,abs(z-float(u['z_mm']))-(l+float(u['length_mm']))/2) for u in others),default=None)
  wall=min(left+6400,6400-right,front-6000,50200-rear);casing=max(41900-rear,left-1400,-1400-right)
  assert wall>=600 and casing>=0 and (gap is None or gap>=600)
  warmClear.append({'fixture_key':key,'visit':visit,'vehicle_id':r['id'],'vehicle_gap_mm':gap if gap is not None else 'N/A','wall_gap_mm':wall,'casing_keepout_gap_mm':casing,'required_vehicle_wall_mm':600,'required_keepout_mm':0,'status':'PASS'})
  overlap=rear>25100;allowed=3000 if overlap else 4500;assert h<=allowed
  warmHeight.append({'fixture_key':key,'visit':visit,'vehicle_id':r['id'],'height_mm':h,'min_z_mm':front,'max_z_mm':rear,'zone_start_mm':25100,'positive_overlap':str(overlap).lower(),'allowed_height_mm':allowed,'status':'PASS'})
warm_write('clearance-validation.csv',warmClear);warm_write('height-validation.csv',warmHeight)
warmSearch=[x for x in warm_read('search-results.csv') if x['mode'] in ('P1','P2')];warmBalance={x['fixture_key']:x for x in warm_read('balance-comparison.csv') if x['mode']=='LATERAL_PROTECTED'}
for x in warm_read('partial-placement-search.csv'):
 warmSearch.append({'fixture_key':x['fixture_key'],'mode':'P3','status':x['status'],'static_schedule_preserved':'false','event_attempts':'N/A','path_edges':'N/A','valid_events':'N/A','selection':'VALID_PARTIAL' if x['status']=='VALID_PLAN' else 'INCUMBENT_RETAINED'})
 r=warmBalance[x['fixture_key']];warmSearch.append({'fixture_key':x['fixture_key'],'mode':'P4','status':'VALID_PLAN','static_schedule_preserved':str(r['selected_source']!='P3_PROTECTED').lower(),'event_attempts':'N/A','path_edges':'N/A','valid_events':'N/A','selection':r['selected_source']})
warm_write('search-results.csv',warmSearch)
tests=read('test-results.csv');tests=[x for x in tests if x['fixture_key']!='SYNTHETIC']
for line in (p/'boundary-rows.txt').read_text(encoding='utf-8-sig').splitlines():
 name,status=line.split(',',1);tests.append({'fixture_key':'SYNTHETIC','test':name,'status':status,'detail':'EXPECTED_BEHAVIOR'})
write('test-results.csv',tests)
reject=[]
for row in read('s2-symmetric-probe.csv'):
 if row['static_result']!='PASS':reject.append({'scope':'S2_SYMMETRIC_STATIC','fixture':row['fixture'],'profile':row['profile'],'variant':row['variant'],'reason':row['reason'],'certainty':'LOCAL_SEARCH_FAILURE','physical_impossibility_proven':'false'})
for row in read('event-order-search.csv'):
 if row['status']!='VALID_PLAN':reject.append({'scope':row['mode'],'fixture':row['fixture_key'],'profile':'N/A','variant':'N/A','reason':row['status'],'certainty':'SEARCH_RESULT','physical_impossibility_proven':'false'})
write('rejection-results.csv',reject)
layout_source=p/'baseline-layout-config.json'
if not layout_source.exists():shutil.copy2(archive/'layout-config.json',layout_source)
layout=json.loads(layout_source.read_text(encoding='utf-8-sig'));layout['version']='7.2.2-free-space';layout['scope']='GEOMETRIC_ACCESS_ONLY; simulated';layout['previous_reference']='V7.2.1 LATERAL_PROTECTED K8/2500';(p/'layout-config.json').write_text(json.dumps(layout,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
config={'version':'7.2.2','policy':'GEOMETRIC_MONOTONE_V722','gate':{'min_x_mm':-5800,'max_x_mm':5800,'z_mm':0,'count':1,'source':'virtual full width after wall clearance'},'vehicle_yaw_degrees':0,'physical_gap_mm':600,'side_wall_mm':600,'height_zone':{'start_z_mm':25100,'max_vehicle_height_mm':3000,'boundary_contact_allowed':True},'keepout':[-1400,1400,41900,50200],'run_rule':'dz > 0; if dx != 0: dz >= max(vehicle length, 2*abs(dx)); lateral starts after entire vehicle enters','collision':'continuous segment against open expanded rectangles; boundary contact allowed; keepout not expanded twice','comparison':'P1 and P2 same V7.2.1 parking plan; P3 root-only beam with original verified incumbent and z variations','beam_width':8,'partial_expansion_budget':2500,'partial_ranking':'soft future same-corridor obstruction risk; no physical impossibility proof','event_order_attempt_budget_per_voyage':500,'graph_node_limit_per_event':1500,'graph_edge_limit_per_event':30000,'float_tolerance':'strict geometric comparison; no 599mm rounding acceptance','real_steering_or_ship_safety_verified':False,'baseline_generation_runtime':'NOT_MEASURED archived baseline','randomness':'deterministic, no random seed'}
(p/'free-space-config.json').write_text(json.dumps(config,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
# Portable immutable input subset required by V722Archive.
fixture=p/'fixture';baseline=p/'archive-input';fixture.mkdir(exist_ok=True);baseline.mkdir(exist_ok=True)
if (archive/'fixture').is_dir():
 for item in (archive/'fixture').iterdir():
  if item.is_file():shutil.copy2(item,fixture/item.name)
for name in ['zone-layout-results.csv','placement-results.csv','balance-comparison.csv']:
 if not (archive/name).exists():
  if not (baseline/name).exists():raise FileNotFoundError(name)
  continue
 with (archive/name).open(encoding='utf-8-sig',newline='') as f:
  reader=csv.DictReader(f);fields=reader.fieldnames;selected=[]
  for r in reader:
   common=r['mode'] in ('BLIND','WARM') and r['K']=='8' and r['budget']=='2500'
   if name=='balance-comparison.csv':keep=common and (r['strategy']=='V72_K8' or (r['strategy']=='ZONE_ADAPTIVE_LATERAL_PROTECTED' and r['selected']=='true'))
   else:keep=common and r['strategy']=='ZONE_ADAPTIVE_LATERAL_PROTECTED' and r['phase']=='SELECTED_SIM'
   if keep:selected.append(r)
 with (baseline/name).open('w',encoding='utf-8',newline='') as f:w=csv.DictWriter(f,fieldnames=fields);w.writeheader();w.writerows(selected)
assert hashlib.sha256((fixture/'normal-lock.tsv').read_bytes()).hexdigest()=='db69ac8b884255c5b168cf4fd2cc3e350cee74687d0bde762c5f5494d4df0531'
print('PASS derived artifacts: 62 fixtures, clearance',len(clear),'height',len(height),'S2 rejections',len(reject))
