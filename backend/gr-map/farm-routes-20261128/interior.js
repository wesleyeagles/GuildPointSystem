// Private presentation only: native coordinates and statistics are never modified.
function wallTriangle(a,b,c){
  const u=b.clone().sub(a),v=c.clone().sub(a),n=u.cross(v);
  return n.lengthSq()>0 && Math.abs(n.y)/n.length()<.45;
}
const solidIndices=[],wallIndices=[],pos=geo.getAttribute('position');
for(let i=0;i<pos.count;i+=3){
  const points=[0,1,2].map(k=>new THREE.Vector3().fromBufferAttribute(pos,i+k));
  (wallTriangle(...points)?wallIndices:solidIndices).push(i,i+1,i+2);
}
function subset(indices){const g=new THREE.BufferGeometry();g.setAttribute('position',pos);g.setAttribute('color',geo.getAttribute('color'));g.setIndex(indices);return g;}
const interiorGroup=new THREE.Group(),solidGeometry=subset(solidIndices),wallGeometry=subset(wallIndices);
interiorGroup.add(new THREE.Mesh(solidGeometry,mat));
const wallMaterial=new THREE.ShaderMaterial({side:THREE.DoubleSide,transparent:true,depthWrite:false,vertexColors:true,
  uniforms:{...mat.uniforms,opacity:{value:.10}},vertexShader:mat.vertexShader,
  fragmentShader:'varying vec3 C;varying float Y;uniform float cut;uniform float low;uniform float opacity;void main(){if(Y>cut||Y<low)discard;gl_FragColor=vec4(C,opacity);}'});
const walls=new THREE.Mesh(wallGeometry,wallMaterial);interiorGroup.add(walls);
const edgeMaterial=new THREE.ShaderMaterial({transparent:true,depthWrite:false,
  uniforms:{...mat.uniforms,opacity:{value:.22}},
  vertexShader:'varying float Y;void main(){Y=position.y;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',
  fragmentShader:'varying float Y;uniform float cut;uniform float low;uniform float opacity;void main(){if(Y>cut||Y<low)discard;gl_FragColor=vec4(.35,.65,.75,opacity);}'});
const wallEdges=new THREE.LineSegments(new THREE.EdgesGeometry(wallGeometry,25),edgeMaterial);interiorGroup.add(wallEdges);world.add(interiorGroup);
function setInterior(){
  const enabled=document.getElementById('interior').checked;
  nativeMesh.visible=!enabled;interiorGroup.visible=enabled;
  const opacity=+document.getElementById('wallOpacity').value/100;
  wallMaterial.uniforms.opacity.value=opacity;walls.visible=opacity>0;
  wallEdges.visible=document.getElementById('outlines').checked;
  document.getElementById('wallValue').textContent=Math.round(opacity*100)+'%';
  render();
}
setInterior();
if(new URLSearchParams(location.search).has('qa')){
  try{
    const v=(x,y,z)=>new THREE.Vector3(x,y,z);
    if(wallTriangle(v(0,0,0),v(1,0,0),v(0,0,1)))throw Error('floor classified as wall');
    if(wallTriangle(v(0,0,0),v(1,.5,0),v(0,0,1)))throw Error('ramp classified as wall');
    if(!wallTriangle(v(0,0,0),v(0,1,0),v(0,0,1)))throw Error('wall classified as floor');
    if(solidIndices.length+wallIndices.length!==pos.count||!wallIndices.length||!solidIndices.length)throw Error('triangle loss');
    if(wallMaterial.depthWrite||mat.transparent||wallMaterial.uniforms.cut!==mat.uniforms.cut||edgeMaterial.uniforms.low!==mat.uniforms.low)throw Error('material/clip contract');
    document.getElementById('interior').checked=false;setInterior();if(!nativeMesh.visible||interiorGroup.visible)throw Error('original mode');
    document.getElementById('interior').checked=true;setInterior();if(nativeMesh.visible||!interiorGroup.visible)throw Error('interior mode');
    selectFloor(String(floors[0].id));if(markers.some(m=>m.mesh.visible&&m.r.floor!==floors[0].id))throw Error('floor isolation');
    preset('all');document.body.dataset.interiorQa='PASS: classification, triangle conservation, opacity, clipping, toggle, floors';
  }catch(e){document.body.dataset.interiorQa='FAIL: '+e.message}
}
