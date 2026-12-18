import csv,json,math
from pathlib import Path
from collections import Counter
root=Path(__file__).parent

def read(p):
 with p.open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
def write(p,rows,fields=None):
 if not rows:return
 with p.open('w',encoding='utf-8',newline='') as f:
  w=csv.DictWriter(f,fieldnames=fields or list(rows[0]));w.writeheader();w.writerows(rows)
policies={'HEIGHT_OFF':root/'off','STERN_3000':root/'on'}
for filename in ['test-results.csv','search-budget-results.csv','placement-results.csv','lane-results.csv','leg-results.csv','clearance-validation.csv']:
 combined=[]
 for policy,d in policies.items():
  for row in read(d/filename):
   row={'height_policy':policy,**row}
   if filename=='clearance-validation.csv':row['case_key']=policy+'/'+row['case_key']
   else:row.setdefault('wall_gap_mm','600')
   combined.append(row)
 if filename=='clearance-validation.csv':
  with (root/'clearance-boundary-rows.txt').open(encoding='utf-8-sig',newline='') as f:
   fields=['case_key','vehicle_id','relation','actual_mm','required_mm','status','note']
   for values in csv.reader(f):combined.append({'height_policy':'BOUNDARY',**dict(zip(fields,values))})
 write(root/filename,combined)

summaries=read(root/'test-results.csv'); positions=read(root/'placement-results.csv'); segments=read(root/'leg-results.csv')
def key(x):return tuple(x[t] for t in ['scenario','profile','layout_id','mode','phase','strategy','objective','cap_ratio'])
by_policy={(x['height_policy'],key(x)):x for x in summaries}
comparison=[]
for x in summaries:
 if x['height_policy']!='HEIGHT_OFF':continue
 y=by_policy.get(('STERN_3000',key(x)))
 if y is None:raise AssertionError(('unpaired',key(x)))
 same=x['placed_ids']==y['placed_ids']
 direct=sum(r.split(':')[-1] in ('HEIGHT_LIMIT','HEIGHT_ZONE_LENGTH_INFEASIBLE') for r in y['rejections'].split('|') if r)
 comparison.append({'scenario':x['scenario'],'profile':x['profile'],'layout_id':x['layout_id'],'cap_ratio':x['cap_ratio'],'mode':x['mode'],'phase':x['phase'],'strategy':x['strategy'],'objective':x['objective'],'off_count':x['placed_count'],'stern_count':y['placed_count'],'delta_count':int(y['placed_count'])-int(x['placed_count']),'off_ids':x['placed_ids'],'stern_ids':y['placed_ids'],'same_vehicle_set':str(same).lower(),'stern_rejections':y['rejections'],'direct_height_reason_count':direct,'off_E':x['E_max'],'stern_E':y['E_max'],'off_Ew':x['Ew_max'],'stern_Ew':y['Ew_max'],'off_max_Mx_kgm':x['max_abs_Mx_kgm'],'stern_max_Mx_kgm':y['max_abs_Mx_kgm'],'off_max_Mz_kgm':x['max_abs_Mz_kgm'],'stern_max_Mz_kgm':y['max_abs_Mz_kgm'],'balance_comparable':str(same).lower(),'off_setup_ms':x['setup_ms'],'stern_setup_ms':y['setup_ms'],'off_search_ms':x['search_ms'],'stern_search_ms':y['search_ms'],'off_validation_ms':x['validation_ms'],'stern_validation_ms':y['validation_ms'],'off_wall_ms':x['wall_total_ms'],'stern_wall_ms':y['wall_total_ms']})
write(root/'height-comparison.csv',comparison)
height=[]
for p in positions:
 x=float(p['x_mm']);z=float(p['z_mm']);w=float(p['width_mm']);l=float(p['length_mm']);h=int(p['height_mm']);overlap=z+l/2>19335 and z-l/2<38670 and x+w/2>-6087.5 and x-w/2<6087.5
 policy=p['height_policy'];valid=policy=='HEIGHT_OFF' or not overlap or h<=3000
 if not valid:raise AssertionError(('unexpected height failure',p))
 k='/'.join([policy,p['scenario'],p['profile'],p['layout_id'],p['mode'],p['phase'],p['strategy'],p['objective'],'cap='+p['cap_ratio']])
 height.append({'case_key':k,'vehicle_id':p['vehicle_id'],'height_mm':h,'zone_id':'COVERED_STERN' if policy!='HEIGHT_OFF' else 'HEIGHT_OFF','max_vehicle_height_mm':'3000' if policy!='HEIGHT_OFF' else 'N/A','min_x_mm':x-w/2,'max_x_mm':x+w/2,'min_z_mm':z-l/2,'max_z_mm':z+l/2,'overlap':str(overlap).lower(),'expected':'PASS','actual':'PASS','rejection_reason':''})
fields=list(height[0])
with (root/'boundary-rows.txt').open(encoding='utf-8-sig',newline='') as f:
 for row in csv.reader(f):height.append(dict(zip(fields,row)))
write(root/'height-validation.csv',height,fields)
config=json.loads(Path('C:/jh/rampway/docs/stowage/v6.7.1/layout-config.json').read_text(encoding='utf-8-sig'))
config['version']='V6.8';config['policy']['height_zones_enabled']=True;config['default_height_policy']='STERN_3000';config['comparison_height_policy']='HEIGHT_OFF';config['height_zones']=[{'id':'COVERED_STERN','min_x_mm':-6087.5,'max_x_mm':6087.5,'min_z_mm':19335,'max_z_mm':38670,'max_vehicle_height_mm':3000,'heightSource':'SIMULATED','clearHeightMm':None,'verticalClearanceMm':None,'overlap_rule':'positive area; boundary contact allowed'}];config['height_areas_m2']={'open':139.766625,'covered':184.056625,'total':323.82325};config['actual_vessel_clearance_verified']=False
(root/'layout-config.json').write_text(json.dumps(config,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print('PASS merged summaries',len(summaries),'budget',len(read(root/'search-budget-results.csv')),'comparison',len(comparison),'placements',len(positions),'legs',len(segments),'height audit',len(height))
