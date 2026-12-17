#![cfg_attr(not(test), no_std)]
// Android thermal states: 0 none, 1 light, 2 moderate, 3 severe.
fn budget(free_mib: i32, thermal: i32, saving: bool, background: bool) -> i32 {
    if background || thermal >= 3 || free_mib < 384 { return 0; }
    if saving || thermal >= 2 || free_mib < 768 { return 128; }
    if thermal == 1 || free_mib < 1536 { return 192; }
    256
}

#[no_mangle]
pub extern "system" fn Java_dev_linuxpocket_Main_budget(
    _env: usize, _class: usize, free: i32, heat: i32, saving: u8, hidden: u8,
) -> i32 {
    budget(free, heat, saving != 0, hidden != 0)
}

#[cfg(not(test))]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! { loop { core::hint::spin_loop() } }

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn pause() {
        assert_eq!(budget(4096, 3, false, false), 0);
        assert_eq!(budget(4096, 0, false, true), 0);
        assert_eq!(budget(383, 0, false, false), 0);
    }
    #[test] fn limits() {
        assert_eq!(budget(2048, 0, false, false), 256);
        assert_eq!(budget(768, 0, false, false), 192);
        assert_eq!(budget(2048, 2, false, false), 128);
        assert_eq!(budget(2048, 0, true, false), 128);
    }
}

// Debian unpacks its root filesystem into RAM. Do not start it at 128 MiB.
#[no_mangle]
pub extern "system" fn Java_dev_linuxpocket_Main_selectRam(
    _env: usize, _class: usize, limit: i32, requested: i32, debian: u8,
) -> i32 {
    let ram = if requested == 0 { limit } else { requested };
    if ram > limit || (debian != 0 && ram < 192) || !matches!(ram,128|192|256) {
        return 0;
    }
    ram
}

#[test]
fn guest_limits() {
    let select = |limit, requested, guest| Java_dev_linuxpocket_Main_selectRam(0,0,limit,requested,guest);
    assert_eq!(select(128,0,1),0);
    assert_eq!(select(256,128,0),128);
    assert_eq!(select(256,0,1),256);
    assert_eq!(select(256,192,1),192);
    assert_eq!(select(192,256,1),0);
}

#[no_mangle]
pub extern "system" fn Java_dev_linuxpocket_Engine_resources(
    _env: usize, _class: usize, free: i32, heat: i32, saving: u8, arm: u8,
) -> i32 {
    if heat >= 3 || free < if arm != 0 { 1250 } else { 700 } { return 0; }
    let conserve = saving != 0 || heat >= 2;
    let ram = if arm == 0 { 384 } else if conserve || free < 1600 { 768 }
              else if free < 2400 { 1024 } else { 1280 };
    (ram << 8) | if conserve || free < 1500 { 1 } else { 2 }
}

fn expand(src: &[u8], dst: &mut [u32]) {
    for (p, pair) in dst.iter_mut().zip(src.chunks_exact(2)) {
        let v = u16::from_le_bytes([pair[0],pair[1]]) as u32;
        let rgb = ((v & 0xf800)<<8) | ((v & 0x7e0)<<5) | ((v & 31)<<3);
        *p = 0xff000000 | rgb | ((rgb >> 5) & 0x070007) | ((rgb >> 6) & 0x000300);
    }
}

// JNI 1.2 function table slots defined by the JNI specification. No allocations
// or blocking calls while the primitive arrays are pinned.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_linuxpocket_Pixels_expand(
    env: *const *const usize, _class: usize, bytes: usize, ints: usize, count: i32,
) -> u8 {
    type Env = *const *const usize;
    type Length = unsafe extern "system" fn(Env,usize)->i32;
    type Pin = unsafe extern "system" fn(Env,usize,*mut u8)->*mut u8;
    type Release = unsafe extern "system" fn(Env,usize,*mut u8,i32);
    if bytes==0 || ints==0 || count<=0 {return 0}
    let length:Length=core::mem::transmute(*(*env).add(171));
    if count>length(env,bytes)/2 || count>length(env,ints) {return 0}
    let pin:Pin=core::mem::transmute(*(*env).add(222));
    let release:Release=core::mem::transmute(*(*env).add(223));
    let a=pin(env,bytes,core::ptr::null_mut());
    if a.is_null(){return 0}
    let b=pin(env,ints,core::ptr::null_mut());
    if !b.is_null(){
        expand(core::slice::from_raw_parts(a,count as usize*2),
               core::slice::from_raw_parts_mut(b.cast(),count as usize));
        release(env,ints,b,0);
    }
    release(env,bytes,a,2);
    (!b.is_null()) as u8
}

#[test]
fn pixel_and_power() {
    let mut dst=[0;4];
    expand(&[0,248,224,7,31,0,255,255],&mut dst);
    assert_eq!(dst,[0xffff0000,0xff00ff00,0xff0000ff,0xffffffff]);
    assert_eq!(Java_dev_linuxpocket_Engine_resources(0,0,3000,0,0,1),1024*256+2);
    assert_eq!(Java_dev_linuxpocket_Engine_resources(0,0,3000,2,0,1),768*256+1);
    assert_eq!(Java_dev_linuxpocket_Engine_resources(0,0,500,0,0,1),0);
}

#[test]
fn desktop_profile() {
    let pick = |free,heat,saving| Java_dev_linuxpocket_Engine_resources(0,0,free,heat,saving,1);
    assert_eq!(pick(1800,1,0), (1024<<8)|2);
    assert_eq!(pick(1800,2,0), (768<<8)|1);
    assert_eq!(pick(2800,0,1), (768<<8)|1);
    assert_eq!(pick(1800,3,0),0);
}
