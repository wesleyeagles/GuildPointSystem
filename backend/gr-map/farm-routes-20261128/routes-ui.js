// Private offline route overlays; physical traversal remains untested.
const routeGroup=new THREE.Group();world.add(routeGroup);
let routeLabels=[],activeRoute=null;
const floors=[...DATA.floors].filter(f=>DATA.locations.some(r=>r.floor===f.id));
const floorSelect=document.getElementById('floorSelect');
floorSelect.innerHTML='<option value="">Todos os pisos</option>'+floors.map((f,i)=>'<option value="'+f.id+'">Nível '+(i+1)+' · Y '+Math.round(f.minY)+' a '+Math.round(f.maxY)+'</option>').join('');

function clearRoute(){
  for(const child of [...routeGroup.children]){child.geometry.dispose();child.material.dispose();routeGroup.remove(child)}
  routeLabels.forEach(x=>x.el.remove());routeLabels=[];activeRoute=null;
}
function linePath(points,color){
  const coords=points.map(p=>new THREE.Vector3(p[0],p[1]+8,p[2]));
  const mesh=new THREE.Line(new THREE.BufferGeometry().setFromPoints(coords),new THREE.LineBasicMaterial({color,depthTest:false}));mesh.renderOrder=4;routeGroup.add(mesh);
}
function routeLabel(point,text,click){
  const el=document.createElement('button');el.className='mark routeMark';el.textContent=text;el.onclick=click;
  document.getElementById('labels').append(el);routeLabels.push({point:new THREE.Vector3(...point),el});
}
function fitPoints(points){
  const box=new THREE.Box3().setFromPoints(points.map(p=>new THREE.Vector3(...p)));
  center=box.getCenter(new THREE.Vector3());const size=box.getSize(new THREE.Vector3());
  distance=Math.max(6500,Math.hypot(size.x,size.z)*1.65,size.y*world.scale.y*2.8);pitch=.77;yaw=.48;
}
function selectFloor(value){
  clearRoute();floorSelect.value=value;
  if(value===''){preset('all');return}
  const id=Number(value),floor=floors.find(f=>f.id===id);if(!floor)return;
  focusFloor=id;mat.uniforms.low.value=floor.minY-25;mat.uniforms.cut.value=floor.maxY+65;
  document.getElementById('cut').value=mat.uniforms.cut.value;document.getElementById('cutText').textContent=Math.round(mat.uniforms.cut.value);document.getElementById('band').checked=false;
  const rows=DATA.locations.filter(r=>r.floor===id);fitPoints(rows.map(r=>[r.x,r.y,r.z]));
  document.getElementById('viewName').textContent='Piso isolado · Y '+Math.round(floor.minY)+' a '+Math.round(floor.maxY)+' · separação visual '+world.scale.y+'×';
  updateMarkers();updateRouteList();
}
function updateRouteList(){
  const tier=document.getElementById('routeTier').value;
  const routes=NAV.routes.filter(r=>(focusFloor===null||r.floor===focusFloor)&&(!tier||r.tier===+tier)).sort((a,b)=>b.recent6h-a.recent6h||a.length-b.length);
  document.getElementById('routes').innerHTML=routes.length?routes.map(r=>'<button class="routeChoice" onclick="selectRoute(\''+r.id+'\')"><b>'+r.id+' · GR'+r.tier+' · Y '+r.y+'</b><br>'+r.stops.length+' paradas · tipos '+r.types.join('/')+' · '+r.identities+' identidades históricas · '+r.recent6h+' novas nas últimas 6h</button>').join(''):'<p class="hint">Nenhum roteiro conectado confirmado para esta seleção. Pontos isolados continuam visíveis.</p>';
}
function selectRoute(id){
  const r=NAV.routes.find(x=>x.id===id);if(!r)return;
  selectFloor(String(r.floor));activeRoute=r;
  const minY=Math.min(...r.segments.map(s=>s.heightRange[0])),maxY=Math.max(...r.segments.map(s=>s.heightRange[1]));
  mat.uniforms.low.value=minY-25;mat.uniforms.cut.value=maxY+65;
  document.getElementById('cut').value=mat.uniforms.cut.value;document.getElementById('cutText').textContent=Math.round(mat.uniforms.cut.value);
  document.getElementById('tier').value=String(r.tier);document.getElementById('type').value='';
  r.segments.forEach(segment=>linePath(segment.points,r.tier===6?'#e6a8ff':'#ffe287'));
  const stops=r.stops.map(id=>DATA.locations.find(x=>x.clusterId===id));
  stops.forEach((s,i)=>routeLabel([s.x,s.y+20,s.z],(i+1)+' · '+s.clusterId,()=>show(s)));
  fitPoints(r.segments.flatMap(s=>s.points));
  document.getElementById('viewName').textContent=r.id+' · GR'+r.tier+' · '+r.length+' unidades · percurso Y '+Math.round(minY)+' a '+Math.round(maxY);
  document.getElementById('selection').innerHTML='<b>'+r.id+' — sequência de visita, não ciclo de respawn</b><p>Tipos '+r.types.join(', ')+'. '+r.recent6h+' novos encontros nas últimas 6h; '+r.identities+' identidades históricas somadas; não é quantidade disponível agora.</p>'+stops.map((s,i)=>'<div class="spot" onclick="show(DATA.locations.find(x=>x.clusterId===\''+s.clusterId+'\'))">'+(i+1)+'. '+esc(s.name)+'<br><small>'+s.recent6h+' novas nas últimas 6h / '+s.distinctSerials+' acumuladas · mediana '+(s.medianMinutes===null?'insuficiente':s.medianMinutes+' min')+' entre avistamentos</small></div>').join('')+'<p class="hint">Linha apoiada em triângulos conectados e sem interseção estática no corredor amostrado. Não testada com o personagem; elementos dinâmicos e largura real do avatar não foram validados.</p>';
  updateMarkers();
  if(maxY-minY>30)document.getElementById('selection').insertAdjacentHTML('afterbegin','<p><b>Inclui mudança de altura:</b> o caminho passa por Y '+Math.round(minY)+' a '+Math.round(maxY)+'. Os pisos de passagem foram revelados; as estatísticas continuam restritas ao piso das paradas.</p>');
}
function selectConnection(index){
  const c=NAV.connections[index];clearRoute();if(!c.route)return;
  focusFloor=null;floorSelect.value='';document.getElementById('tier').value='56';
  mat.uniforms.low.value=c.route.heightRange[0]-30;mat.uniforms.cut.value=c.route.heightRange[1]+65;
  document.getElementById('cut').value=mat.uniforms.cut.value;document.getElementById('cutText').textContent=Math.round(mat.uniforms.cut.value);
  linePath(c.route.points,'#6ff0b0');fitPoints(c.route.points);
  routeLabel(c.route.points[0],c.from,()=>preset(c.from.toLowerCase()));routeLabel(c.route.points.at(-1),c.to,()=>preset(c.to.toLowerCase()));
  document.getElementById('viewName').textContent=c.from+' → '+c.to+' · continuidade geométrica verificada';
  document.getElementById('selection').innerHTML='<b>Conexão '+c.from+' → '+c.to+'</b><p>'+c.route.triangleCount+' triângulos contínuos · '+c.route.length+' unidades<br>Altura: '+c.route.heightRange.join(' a ')+'<br>Inclinação máxima: '+c.route.maxSlope+'°</p><p class="hint">Arestas 3D comuns e corredor de interseção estática verificados. Isso não certifica a travessia em jogo. Outras ligações não confirmadas não são desenhadas.</p>';
  updateMarkers();updateRouteList();
}
function panCamera(dx,dy){
  const k=distance/Math.max(stage.clientHeight,1)*.65;
  center.x+=(-dx*Math.cos(yaw)+dy*Math.sin(yaw))*k;
  center.z+=(dx*Math.sin(yaw)+dy*Math.cos(yaw))*k;render();
}
function wideMode(){document.body.classList.toggle('wide');render()}
document.getElementById('connections').innerHTML=NAV.connections.map((c,i)=>c.route?'<button class="routeChoice" onclick="selectConnection('+i+')">'+c.from+' → '+c.to+' · '+c.route.maxSlope+'°<br>Continuidade geométrica verificada</button>':'<p class="hint">'+c.from+' → '+c.to+': ligação não confirmada; não implica ausência de passagem.</p>').join('');
updateRouteList();
