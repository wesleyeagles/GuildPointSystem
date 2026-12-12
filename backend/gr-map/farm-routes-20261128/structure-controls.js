// Visibility edits are presentation only. Navigation and observations use the full native mesh.
const trianglePieces=new Uint32Array(Uint8Array.from(atob(STRUCTURES.trianglePieces),c=>c.charCodeAt(0)).buffer);
if(trianglePieces.length*3!==pos.count)throw Error('Structure/geometry revision mismatch');
let selectedPiece=null,hiddenPieces=new Set(),hideHistory=[];
const highlightGeometry=new THREE.BufferGeometry();highlightGeometry.setAttribute('position',pos);highlightGeometry.setIndex([]);
const highlight=new THREE.Mesh(highlightGeometry,new THREE.MeshBasicMaterial({color:'#fff079',transparent:true,opacity:.45,depthWrite:false,side:THREE.DoubleSide}));world.add(highlight);
function selectedPieces(){
  if(selectedPiece===null)return [];
  const p=STRUCTURES.pieces[selectedPiece];
  return document.getElementById('structureScope').value==='group'?STRUCTURES.pieces.filter(x=>x.group===p.group).map(x=>x.id):[p.id];
}
function selectionChanged(){
  const ids=new Set(selectedPieces()),indices=[];
  for(let i=0;i<trianglePieces.length;i++)if(ids.has(trianglePieces[i])&&!hiddenPieces.has(trianglePieces[i]))indices.push(i*3,i*3+1,i*3+2);
  highlightGeometry.setIndex(indices);
  const p=selectedPiece===null?null:STRUCTURES.pieces[selectedPiece];
  document.getElementById('structureSelection').textContent=p?'Peça '+p.id+' · grupo BSP '+p.group+' · material '+p.material+' · '+ids.size+' peça(s) / '+indices.length/3+' faces. Confira o realce antes de ocultar.':'Ative a seleção e clique na estrutura. Os pontos continuam sendo avistamentos, não dummies confirmados.';
  document.getElementById('hideStructure').disabled=!indices.length;render();
}
function applyHidden(){
  const visible=[];
  for(let i=0;i<trianglePieces.length;i++)if(!hiddenPieces.has(trianglePieces[i]))visible.push(i*3,i*3+1,i*3+2);
  geo.setIndex(visible);
  solidGeometry.setIndex(solidIndices.filter(i=>!hiddenPieces.has(trianglePieces[Math.floor(i/3)])));
  wallGeometry.setIndex(wallIndices.filter(i=>!hiddenPieces.has(trianglePieces[Math.floor(i/3)])));
  wallEdges.geometry.dispose();wallEdges.geometry=new THREE.EdgesGeometry(wallGeometry,25);
  document.getElementById('hiddenCount').textContent=hiddenPieces.size+' peças ocultas — não altera colisões nem rotas';
  document.getElementById('undoStructure').disabled=!hideHistory.length;
  selectionChanged();
}
function hideSelected(){
  const ids=selectedPieces().filter(id=>!hiddenPieces.has(id));if(!ids.length)return;
  hideHistory.push(ids);ids.forEach(id=>hiddenPieces.add(id));selectedPiece=null;applyHidden();
}
function undoHide(){const ids=hideHistory.pop();if(ids)ids.forEach(id=>hiddenPieces.delete(id));applyHidden()}
function restoreStructures(){hiddenPieces.clear();hideHistory=[];selectedPiece=null;applyHidden()}
renderer.domElement.addEventListener('pointerup',e=>{
  if(!document.getElementById('pickStructure').checked||!drag||Math.hypot(e.clientX-drag.startX,e.clientY-drag.startY)>=5)return;
  e.stopImmediatePropagation();drag=null;
  const rect=renderer.domElement.getBoundingClientRect(),ray=new THREE.Raycaster();
  ray.setFromCamera(new THREE.Vector2((e.clientX-rect.left)/rect.width*2-1,-(e.clientY-rect.top)/rect.height*2+1),camera);
  const objects=interiorGroup.visible?[interiorGroup.children[0],walls]:[nativeMesh];
  // Raycaster does not know the shader cut: ignore hits above/below the displayed floor.
  const hit=ray.intersectObjects(objects).find(h=>{const y=h.point.y/world.scale.y;return y<=mat.uniforms.cut.value&&y>=mat.uniforms.low.value});
  selectedPiece=hit?trianglePieces[Math.floor(hit.face.a/3)]:null;selectionChanged();
},true);
selectionChanged();
if(new URLSearchParams(location.search).has('qa')){
  try{
    const before=markers.map(m=>m.r),all=pos.count;
    selectedPiece=0;document.getElementById('structureScope').value='piece';hideSelected();
    if(geo.index.count!==all-STRUCTURES.pieces[0].triangles*3)throw Error('wrong piece hidden');
    if(solidGeometry.index.count+wallGeometry.index.count!==geo.index.count)throw Error('inconsistent modes');
    undoHide();if(geo.index.count!==all||hiddenPieces.size)throw Error('undo');
    selectedPiece=0;document.getElementById('structureScope').value='group';const group=selectedPieces();hideSelected();
    if(group.some(id=>!hiddenPieces.has(id)))throw Error('group');
    restoreStructures();if(geo.index.count!==all||markers.some((m,i)=>m.r!==before[i]))throw Error('data modified');
    document.getElementById('structureScope').value='piece';
    document.body.dataset.structuresQa='PASS: native pieces, group, both modes, undo, restore, data preserved';
  }catch(e){document.body.dataset.structuresQa='FAIL: '+e.message}
}
