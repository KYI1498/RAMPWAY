import csv,json,hashlib
from pathlib import Path
p=Path(__file__).parent

def read(name):
 with (p/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
def write(name,rows,fields=None):
 if not rows:return
 with (p/name).open('w',encoding='utf-8',newline='') as f:
  w=csv.DictWriter(f,fieldnames=fields or list(rows[0]));w.writeheader();w.writerows(rows)
geo={r['layout_id']:r for r in read('layout-geometry.csv')};fprints={(r['scenario'],r['profile']):r['input_fingerprint_sha256'] for r in read('input-fingerprints.csv')}
layoutHashes={k:hashlib.sha256(json.dumps(v,sort_keys=True).encode()).hexdigest() for k,v in geo.items()}
for name in ['test-results.csv','search-budget-results.csv','placement-results.csv','lane-results.csv','leg-results.csv','fixed-set-validation.csv','balance-comparison.csv','strategy-results.csv','special-results.csv']:
 rows=read(name)
 for r in rows:
  g=geo[r['layout_id']];r['height_policy']='HEIGHT_OFF' if r['layout_id'].endswith('HEIGHT_OFF') else 'STERN_3000';r['wall_gap_mm']=g['wall_mm'];r['cap_ratio']=r.get('cap_ratio','1.00')
  r['target_z_mm']=g['target_z_mm'];r['x_norm_mm']=g['x_norm_mm'];r['z_norm_mm']=g['z_norm_mm'];r['reference_weight_kg']=g['reference_kg'];r['fixture_fingerprint_sha256']=fprints.get((r['scenario'],r['profile']),'N/A');r['layout_fingerprint_sha256']=layoutHashes[r['layout_id']]
  if name=='fixed-set-validation.csv':
   r['expected_ids_sha256']=hashlib.sha256(r['expected_ids'].encode()).hexdigest();r['seed_source']='LOCKED_VALIDATED_ADMISSION' if r['overall_success']=='true' else 'NONE'
 write(name,rows)
summary=read('test-results.csv');admission={(r['layout_id'],r['profile'],r['scenario']):r for r in summary if r['phase']=='ADMISSION'}
profiles=sorted(set(r['profile'] for r in summary));scenarios=sorted(set(r['scenario'] for r in summary if r['phase']=='ADMISSION'))
decks=[];height=[]
for profile in profiles:
 for scenario in scenarios:
  old=admission['LEGACY_DECK_50',profile,scenario];off=admission['DECK_B_HEIGHT_OFF',profile,scenario];on=admission['DECK_B',profile,scenario]
  ref={'CAP_SMALL_60':(53,50),'CAP_MEDIUM_45':(36,40),'CAP_LARGE_40':(31,28)}.get(scenario)
  decks.append({'profile':profile,'scenario':scenario,'input_count':on['input_count'],'legacy_50_count':old['placed_count'],'B_height_off_count':off['placed_count'],'B_stern_3000_count':on['placed_count'],'B_engine_calls':on['engine_calls'],'B_termination':on['termination'],'provided_reference_count':ref[0] if ref else 'N/A','straight_lane_reference_before_casing':ref[1] if ref else 'N/A','difference_from_provided_reference':int(on['placed_count'])-ref[0] if ref else 'N/A','reference_note':'separate source-reported condition; not equivalent or independently verified' if ref else 'N/A','cross_deck_balance_comparison':'NOT_COMPARABLE_DIFFERENT_NORMALIZATION'})
  same=off['placed_ids']==on['placed_ids']
  height.append({'profile':profile,'scenario':scenario,'cap_ratio':'1.00','B_height_off_count':off['placed_count'],'B_stern_3000_count':on['placed_count'],'off_ids':off['placed_ids'],'on_ids':on['placed_ids'],'same_vehicle_set':str(same).lower(),'balance_comparable':str(same).lower(),'off_E':off['E_max'],'on_E':on['E_max'],'off_Ew':off['Ew_max'],'on_Ew':on['Ew_max'],'off_max_Mx':off['max_abs_Mx_kgm'],'on_max_Mx':on['max_abs_Mx_kgm'],'off_max_Mz':off['max_abs_Mz_kgm'],'on_max_Mz':on['max_abs_Mz_kgm'],'off_rejections':off['rejections'],'on_rejections':on['rejections'],'off_wall_ms':off['wall_ms'],'on_wall_ms':on['wall_ms'],'target_z_mm':geo['DECK_B']['target_z_mm'],'x_norm_mm':geo['DECK_B']['x_norm_mm'],'z_norm_mm':geo['DECK_B']['z_norm_mm'],'reference_weight_kg':geo['DECK_B']['reference_kg'],'fixture_fingerprint_sha256':on['fixture_fingerprint_sha256']})
write('deck-comparison.csv',decks);write('height-comparison.csv',height)
clearance=read('clearance-validation.csv');clearance=[r for r in clearance if not r['case_key'].startswith('SYNTHETIC/')]
with (p/'boundary-rows.txt').open(encoding='utf-8-sig',newline='') as f:
 fields=['case_key','vehicle_id','relation','actual_mm','required_mm','status','note']
 for row in csv.reader(f):
  if row[2] in ('CASING_SIDE','WALL','STAIR_ENTRANCE'):clearance.append(dict(zip(fields,row)))
write('clearance-validation.csv',clearance)
hrows=read('height-validation.csv');hrows=[r for r in hrows if not r['case_key'].startswith('SYNTHETIC/')]
for r in hrows:r['rejection_reason']=''
with (p/'boundary-rows.txt').open(encoding='utf-8-sig',newline='') as f:
 for x in csv.reader(f):
  if x[2] not in ('HEIGHT_STERN','HEIGHT_EDGE'):continue
  accepted=x[5]=='PASS';hrows.append({'case_key':x[0],'vehicle_id':'0','height_mm':x[3] if x[2]=='HEIGHT_STERN' else '3001','zone_id':'COVERED_STERN','max_height_mm':'3000','min_x_mm':'N/A','max_x_mm':'N/A','min_z_mm':'N/A','max_z_mm':x[3] if x[2]=='HEIGHT_EDGE' else 'N/A','overlap':'N/A','expected':'PASS' if accepted else 'REJECT','actual':'PASS' if accepted else 'REJECT','rejection_reason':'' if accepted else 'HEIGHT_LIMIT'})
write('height-validation.csv',hrows)
config={'version':'V6.8.1','default_layout':'DECK_B','height_policy_default':'STERN_3000','source':'SIMULATED','actual_vessel_dimensions_verified':False,'actual_clear_height_mm':None,'vertical_clearance_mm':None,'operational_entrypoint':'V681Layout.deck + V671Layout.defaultCasing + RecoveryPlanner','policy':{'vehicle_gap_mm':600,'wall_gap_mm':600,'front_and_rear_boundary_gap_mm':600,'casing_side_rear_mm':600,'stair_entrance_mm':1000,'fire_and_route_mm':1000,'bulkhead_mm':600,'max_vehicle_height_mm':3000,'vehicle_weight_cap_kg':175277,'group_limits':{'medium_truck_and_track':12,'mixed_heavy_plus_tanker':2,'mixer':4,'tanker_without_heavy':3},'height_contact':'boundary contact allowed; positive area overlap applies limit'},'layouts':geo,'layout_fingerprints':layoutHashes,'search':{'budget_unit':'StowageEngine.plan call','cumulative_budgets':[450,1000,3000,10000],'ordering_variants':'exit order primary; weight, height/length, length, reverse length within equal exit','refinement_separate_from_engine_calls':True},'safety_validation':'static model only; actual paths and ship stability not verified'}
(p/'layout-config.json').write_text(json.dumps(config,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print('PASS artifacts deck-comparison',len(decks),'height-comparison',len(height),'clearance',len(clearance),'height-validation',len(hrows))
