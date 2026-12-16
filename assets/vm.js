"use strict";
const panel=document.querySelector('#screen');
const canvas=panel.querySelector('canvas'), text=panel.firstElementChild;
const info=document.createElement('span');
info.style.cssText="position:fixed;top:0;left:0;padding:5px;background:#10202dda;color:#89edcc;pointer-events:none";
document.body.append(info);
function status(s){info.textContent=s;info.hidden=!s}
window.onerror=(msg)=>status(String(msg));
window.onunhandledrejection=e=>status(String(e.reason));
const ram=Number(new URLSearchParams(location.search).get("ram"))||192;
const debian=new URLSearchParams(location.search).get("os")==="debian";
const boot=debian?{
    bzimage:{url:"debian.bin"},initrd:{url:"debian.img"},
    cmdline:"console=tty0 nomodeset loglevel=3"
}:{cdrom:{url:"tiny.iso"}};
let ready=false, paused=false, hidden=false, busy=false, zoom=1, dx=0, dy=0;
status((debian?"Debian 12":"Tiny Core")+" • "+ram+" МиБ");
const vm=new V86({wasm_path:'v86.wasm',bios:{url:'seabios.bin'},vga_bios:{url:'vgabios.bin'},
    ...boot,memory_size:ram<<20,vga_memory_size:8<<20,
    screen_container:panel,disable_mouse:true,disable_speaker:true,autostart:false});

function fit(){
    for(const node of [canvas,text]){
        if(!node.offsetWidth)continue;
        const k=Math.min(innerWidth/node.offsetWidth,innerHeight/node.offsetHeight)*zoom;
        const mx=Math.max(0,(k*node.offsetWidth-innerWidth)/2);
        const my=Math.max(0,(k*node.offsetHeight-innerHeight)/2);
        dx=Math.max(-mx,Math.min(mx,dx));dy=Math.max(-my,Math.min(my,dy));
        node.style.transform='translate('+dx+'px,'+dy+'px) scale('+k+')';
    }
}
const observer=new ResizeObserver(fit);
observer.observe(canvas);observer.observe(text);window.onresize=fit;
function sync(){
    if(!ready||busy)return;
    if(hidden||paused){vm.stop();status("Пауза");}
    else {vm.run();status("");}
}
function suspend(value){hidden=value;sync()}
function pause(){paused=!paused;sync()}
function store(data){
    return new Promise((resolve,reject)=>{
        const req=indexedDB.open(debian?"pocket-debian12-v1":"pocket-v86-494",1);
        req.onupgradeneeded=()=>req.result.createObjectStore("vm");
        req.onerror=()=>reject(req.error);
        req.onsuccess=()=>{
            const db=req.result;
            const tx=db.transaction("vm",data?"readwrite":"readonly");
            const obj=tx.objectStore("vm");
            const op=data?obj.put(data,"last"):obj.get("last");
            tx.oncomplete=()=>{db.close();resolve(op.result)};
            tx.onabort=()=>{db.close();reject(tx.error)};
        };
    });
}
async function save(){
    if(!ready||busy||hidden)return;
    busy=true;status("Сохранение…");
    let result;
    try{
        await vm.stop();
        await store({ram,state:await vm.save_state()});
        result="Снимок сохранён";
    }catch(e){result="Ошибка сохранения: "+e}
    finally{busy=false;sync();status(result)}
}
vm.add_listener("emulator-ready",async()=>{
    let restored=false;
    try{
        if(location.hash!=="#new"){
            const item=await store();
            if(item){
                if(item.ram!==ram){status("Для снимка выберите "+item.ram+" МиБ");return}
                await vm.restore_state(item.state);restored=true;
            }
        }
        ready=true;sync();
        if(!debian&&!restored)setTimeout(()=>{if(!paused&&!hidden)key(28)},3000);
    }catch(e){status("Ошибка восстановления. Выберите новый запуск. "+e)}
});
function key(n){vm.keyboard_send_scancodes([n,n|128])}
function type(s){return vm.keyboard_send_text(s,50)}
function mouse(name,data){if(ready&&!busy&&!paused)vm.bus.send("mouse-"+name,data)}
function press(left=false,right=false){mouse("click",[left,false,right])}
function click(right){press(!right,right);setTimeout(()=>press(),80)}
let x,y,distance,moved,held,timer,wheel;
panel.ontouchstart=e=>{
    e.preventDefault();clearTimeout(timer);
    const [a,b]=e.touches;
    x=a.clientX;y=a.clientY;wheel=0;
    moved=!!b;held=false;
    if(b)distance=Math.hypot(x-b.clientX,y-b.clientY);
    else timer=setTimeout(()=>{held=true;press(true)},500);
};
panel.ontouchmove=e=>{
    e.preventDefault();
    const [a,b]=e.touches;
    const u=a.clientX,v=a.clientY;
    if(b){
        const d=Math.hypot(u-b.clientX,v-b.clientY);
        if(distance>0)zoom=Math.max(1,Math.min(4,zoom*d/distance));
        distance=d;
        if(zoom>1.03){dx+=u-x;dy+=v-y}
        else {
            zoom=1;wheel+=v-y;
            if(Math.abs(wheel)>20){mouse("wheel",[Math.sign(wheel),0]);wheel=0}
        }
        fit();
    }else if(!distance){
        if(!moved&&Math.hypot(u-x,v-y)<3)return;
        clearTimeout(timer);moved=true;
        mouse("delta",[(u-x)*1.6,(y-v)*1.6]);
    }
    x=u;y=v;
};
panel.ontouchend=e=>{
    clearTimeout(timer);
    if(e.touches.length)return;
    if(held||distance)press();
    else if(!moved)click(false);
    distance=0;
};
panel.ontouchcancel=()=>{clearTimeout(timer);distance=0;press()};
