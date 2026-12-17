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

// Use a single prelaunch snapshot, not guest RSS + Android RSS (they overlap).
fn base_resources(free: i32, heat: i32, saving: bool, arm: bool) -> i32 {
    if heat >= 3 || free < if arm { 1250 } else { 700 } { return 0; }
    let conserve = saving || heat >= 2;
    let ram = if !arm { 384 } else if conserve || free < 1600 { 768 }
              else if free < 2400 { 1024 } else { 1280 };
    (ram << 8) | if conserve || free < 1500 { 1 } else { 2 }
}

// The lower 24 bits hold the usable profile. The upper byte reports a reason
// when an optional work profile was reduced. Keep UI reason text in ResourcePlan.
fn work_decision(free: i32, threshold: i32, heat: i32, saving: bool, arm: bool,
                 want_work: bool, host_cpus: i32) -> i32 {
    let base = base_resources(free, heat, saving, arm);
    if base == 0 || !want_work || !arm { return base; }
    if heat != 0 { return (1 << 24) | base; }
    if saving { return (2 << 24) | base; }
    if host_cpus < 6 { return (3 << 24) | base; }
    if free < 2048 || threshold < 0 { return (4 << 24) | base; }
    // Conservative budgets, not a reservation or a guarantee against Android's LMK.
    // Keep at least 768 MiB for Android, or 256 MiB above its low-memory threshold,
    // plus a separate 256 MiB allowance for QEMU/renderer overhead.
    let reserve = threshold.saturating_add(256).max(768).saturating_add(256);
    let allowed = free.saturating_sub(reserve);
    if allowed < base >> 8 { return (4 << 24) | base; }
    let ram = if free >= 3072 && allowed >= 1536 { 1536 } else { base >> 8 };
    (ram << 8) | 3
}

#[cfg(test)]
fn choose_resources(free: i32, threshold: i32, heat: i32, saving: bool, arm: bool,
                    want_work: bool, host_cpus: i32) -> i32 {
    work_decision(free,threshold,heat,saving,arm,want_work,host_cpus) & 0x00ff_ffff
}

#[no_mangle]
pub extern "system" fn Java_dev_linuxpocket_ResourcePlan_decide(
    _env: usize, _class: usize, free: i32, threshold: i32, heat: i32,
    saving: u8, arm: u8, work: u8, host_cpus: i32,
) -> i32 {
    work_decision(free,threshold,heat,saving!=0,arm!=0,work!=0,host_cpus)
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
    assert_eq!(base_resources(3000,0,false,true),1280*256+2);
    assert_eq!(base_resources(3000,2,false,true),768*256+1);
    assert_eq!(base_resources(500,0,false,true),0);
}

#[test]
fn desktop_profile() {
    let pick = |free,heat,saving| base_resources(free,heat,saving!=0,true);
    assert_eq!(pick(1800,1,0), (1024<<8)|2);
    assert_eq!(pick(1800,2,0), (768<<8)|1);
    assert_eq!(pick(2800,0,1), (768<<8)|1);
    assert_eq!(pick(1800,3,0),0);
}

#[test]
fn work_profile_reserve_and_boundaries() {
    let choose = |free,threshold,heat,saving,host| choose_resources(free,threshold,heat,saving,true,true,host);
    assert_eq!(choose(2047,256,0,false,8),(1024<<8)|2);
    assert_eq!(choose(2048,256,0,false,6),(1024<<8)|3);
    assert_eq!(choose(3071,512,0,false,8),(1280<<8)|3);
    assert_eq!(choose(3072,512,0,false,8),(1536<<8)|3);
    assert_eq!(choose(3072,1025,0,false,8),(1280<<8)|3);
    assert_eq!(choose(3072,1281,0,false,8),(1280<<8)|2);
    assert_eq!(choose(3072,i32::MAX,0,false,8),(1280<<8)|2);
    assert_eq!(choose(3072,-1,0,false,8),(1280<<8)|2);
    assert_eq!(choose(4096,256,0,false,5),(1280<<8)|2);
    assert_eq!(choose(4096,256,1,false,8),(1280<<8)|2);
    assert_eq!(choose(4096,256,2,false,8),(768<<8)|1);
    assert_eq!(choose(4096,256,3,false,8),0);
    assert_eq!(choose(4096,256,0,true,8),(768<<8)|1);
    assert_eq!(choose(0,256,0,false,8),0);
}

#[test]
fn old_profile_and_non_arm_unchanged() {
    for free in [0,699,700,1059,1249,1250,1499,1500,1599,1600,2399,2400,3072,4096] {
        for heat in [0,1,2,3,4] {
            for saving in [false,true] {
                for arm in [true,false] {
                    let original = base_resources(free,heat,saving,arm);
                    assert_eq!(choose_resources(free,384,heat,saving,arm,false,8),original);
                    if !arm { assert_eq!(choose_resources(free,384,heat,saving,arm,true,8),original); }
                }
            }
        }
    }
}
