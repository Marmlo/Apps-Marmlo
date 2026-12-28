import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';

const MAX_BYTES = 100 * 1024 * 1024;
const MAX_JSON = 8 * 1024 * 1024;
const unsupported = new Set(['KHR_draco_mesh_compression','EXT_meshopt_compression','KHR_texture_basisu']);

// GLB 2.0 only, with embedded resources. Never resolve a model's arbitrary network URLs.
export function inspectGlb(buffer) {
  if (!(buffer instanceof ArrayBuffer) || buffer.byteLength < 20 || buffer.byteLength > MAX_BYTES) throw Error('GLB inválido ou superior a 100 MB.');
  const d = new DataView(buffer);
  if (d.getUint32(0,true)!==0x46546c67 || d.getUint32(4,true)!==2 || d.getUint32(8,true)!==buffer.byteLength) throw Error('É necessário um ficheiro GLB 2.0.');
  const n = d.getUint32(12,true);
  if(n<2 || n>MAX_JSON || n>buffer.byteLength-20 || d.getUint32(16,true)!==0x4e4f534a) throw Error('GLB incompleto.');
  const json=JSON.parse(new TextDecoder().decode(new Uint8Array(buffer,20,n)).trim());
  if(json.asset?.version!=='2.0')throw Error('Versão GLB não suportada.');
  for(const entry of [...(json.buffers||[]), ...(json.images||[])])if(entry.uri && !String(entry.uri).startsWith('data:'))throw Error('O GLB deve incluir todas as texturas e geometria.');
  for(const ext of json.extensionsRequired||[])if(unsupported.has(ext))throw Error('Exporta o GLB sem Draco, Meshopt ou KTX2.');
  return json;
}
function release(root){
  const geos=new Set(),mats=new Set(),textures=new Set(),images=new Set();
  root.traverse(o=>{if(o.geometry)geos.add(o.geometry);for(const m of (Array.isArray(o.material)?o.material:o.material?[o.material]:[])){mats.add(m);for(const v of Object.values(m))if(v?.isTexture)textures.add(v)}});
  for(const t of textures){if(t.image?.close)images.add(t.image);t.dispose()}for(const i of images)i.close();for(const m of mats)m.dispose();for(const g of geos)g.dispose();
}
export class GarageViewer {
  constructor(host){
    this.host=host;this.closed=false;this.abort=new AbortController();
    this.scene=new THREE.Scene();
    this.camera=new THREE.PerspectiveCamera(36,1,.05,30);
    this.renderer=new THREE.WebGLRenderer({alpha:true,antialias:true,powerPreference:'low-power'});
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1,1.5));
    this.renderer.outputColorSpace=THREE.SRGBColorSpace;
    this.renderer.toneMapping=THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure=1.15;
    this.renderer.setClearColor(0x000000,0);
    const canvas=this.renderer.domElement;canvas.setAttribute('aria-label','Modelo 3D interativo do veículo');canvas.setAttribute('role','img');host.append(canvas);
    const room=new RoomEnvironment(),pmrem=new THREE.PMREMGenerator(this.renderer);
    this.environment=pmrem.fromScene(room,.05);room.dispose();pmrem.dispose();this.scene.environment=this.environment.texture;
    this.scene.add(new THREE.HemisphereLight(0xe4eeff,0x44484c,1.4));
    for(const [color,intensity,pos] of [[0xffffff,3.8,[4,6,3]],[0xb7d8ff,1.6,[-4,3,-2]],[0xffe6ce,1.1,[0,3,-5]]]){
      const light=new THREE.DirectionalLight(color,intensity);light.position.set(...pos);this.scene.add(light);
    }
    this.controls=new OrbitControls(this.camera,canvas);this.controls.enablePan=true;this.controls.enableDamping=false;
    this.baseDistance=5.1;this.controls.minDistance=this.baseDistance*.42;this.controls.maxDistance=this.baseDistance*2.5;
    this.controls.minPolarAngle=.25;this.controls.maxPolarAngle=Math.PI*.49;this.controls.maxTargetRadius=2.8;
    this.controls.enabled=false;
    this.draw=()=>{if(!this.closed && this.host.clientWidth && this.host.clientHeight)this.renderer.render(this.scene,this.camera)};
    this.controls.addEventListener('change',this.draw);
    this.resize=()=>{if(this.closed)return;const w=this.host.clientWidth,h=this.host.clientHeight;if(!w||!h)return;
      const pose=this.getPose();this.camera.aspect=w/h;this.baseDistance=5.1/Math.max(.63,Math.min(1.25,this.camera.aspect));
      this.controls.minDistance=this.baseDistance*.42;this.controls.maxDistance=this.baseDistance*2.5;
      this.camera.updateProjectionMatrix();this.renderer.setSize(w,h,false);this.setPose(pose);this.draw()};
    this.observer=new ResizeObserver(this.resize);this.observer.observe(host);
    this.reset();this.setEditing(false);
  }
  async load(url,yaw=0,pose=null){
    // Local private URL supplied by the UI. No external URL can reach the renderer.
    if(!/^models\/[a-f0-9]{32}\.glb$/.test(url))throw Error('Referência 3D inválida.');
    const response=await fetch(url,{signal:this.abort.signal,cache:'no-store'});
    if(!response.ok)throw Error('O ficheiro 3D não está neste dispositivo. Importa-o novamente.');
    const size=Number(response.headers.get('Content-Length')||0);if(size>MAX_BYTES)throw Error('Modelo acima de 100 MB.');
    const buffer=await response.arrayBuffer();inspectGlb(buffer);
    const loader=new GLTFLoader();const gltf=await loader.parseAsync(buffer,'');
    if(this.closed){release(gltf.scene);return}
    const box=new THREE.Box3().setFromObject(gltf.scene),dims=box.getSize(new THREE.Vector3()),center=box.getCenter(new THREE.Vector3()),span=Math.max(dims.x,dims.y,dims.z);
    if(!Number.isFinite(span)||span<=0||![center.x,center.y,center.z].every(Number.isFinite)){release(gltf.scene);throw Error('O modelo não contém geometria válida.')}
    this.pivot=new THREE.Group();const inner=new THREE.Group();inner.position.copy(center).multiplyScalar(-1);inner.add(gltf.scene);this.pivot.add(inner);this.pivot.scale.setScalar(3.2/span);this.scene.add(this.pivot);
    this.setYaw(yaw);this.resize();this.setPose(pose);
  }
  setYaw(degrees){if(this.pivot){this.pivot.rotation.y=THREE.MathUtils.degToRad(degrees);this.draw()}}
  setEditing(enabled){
    this.controls.enabled=!!enabled;
    this.renderer.domElement.style.pointerEvents=enabled?'auto':'none';
    this.renderer.domElement.style.touchAction=enabled?'none':'auto';
  }
  getPose(){
    const spherical=new THREE.Spherical().setFromVector3(this.camera.position.clone().sub(this.controls.target));
    const round=n=>Math.round(n*10000)/10000;
    return {theta:round(spherical.theta),phi:round(spherical.phi),zoom:round(spherical.radius/this.baseDistance),target:this.controls.target.toArray().map(round)}
  }
  setPose(pose){
    const p=pose||{theta:.85,phi:1.24,zoom:1,target:[0,0,0]};
    this.controls.target.fromArray(p.target);
    this.camera.position.copy(new THREE.Vector3().setFromSphericalCoords(this.baseDistance*p.zoom,p.phi,p.theta)).add(this.controls.target);
    this.controls.update();this.draw();
  }
  reset(){this.setPose(null)}
  orbit(delta){if(!this.controls.enabled)return;const offset=this.camera.position.clone().sub(this.controls.target);offset.applyAxisAngle(new THREE.Vector3(0,1,0),delta);this.camera.position.copy(this.controls.target).add(offset);this.controls.update();this.draw()}
  zoomBy(factor){if(!this.controls.enabled)return;const pose=this.getPose();pose.zoom=THREE.MathUtils.clamp(pose.zoom*factor,.42,2.5);this.setPose(pose)}
  panBy(x,y){if(!this.controls.enabled)return;const r=new THREE.Vector3(1,0,0).applyQuaternion(this.camera.quaternion),u=new THREE.Vector3(0,1,0).applyQuaternion(this.camera.quaternion),target=this.controls.target.clone().addScaledVector(r,x).addScaledVector(u,y).clampLength(0,2.8),delta=target.clone().sub(this.controls.target);this.controls.target.copy(target);this.camera.position.add(delta);this.controls.update();this.draw()}
  dispose(){
    if(this.closed)return;this.closed=true;this.abort.abort();this.observer.disconnect();this.controls.dispose();
    if(this.pivot)release(this.pivot);this.environment.dispose();this.renderer.dispose();this.renderer.forceContextLoss();this.renderer.domElement.remove();
  }
}
