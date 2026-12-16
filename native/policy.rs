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
