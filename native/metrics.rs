// One short-lived sampler inside Debian. The packaged ARM64 kernel has 4 KiB pages.
use std::fmt::Write as _;
use std::{fs, io, process};

fn cpu(line: &str) -> Option<(u64, u64)> {
    let mut fields = line.split_whitespace();
    if fields.next()? != "cpu" {
        return None;
    }
    let mut total = 0u64;
    let mut idle = 0;
    for i in 0..8 {
        let ticks = fields.next()?.parse::<u64>().ok()?;
        total = total.checked_add(ticks)?;
        if i == 3 || i == 4 {
            idle += ticks;
        }
    }
    Some((total, idle))
}

fn memory(data: &str, key: &str) -> Option<u64> {
    data.lines()
        .find_map(|s| s.strip_prefix(key))?
        .split_whitespace()
        .next()?
        .parse()
        .ok()
}

fn append_task(row: &mut String, data: &[u8], pid: u32) -> Option<()> {
    // comm can include whitespace, closing brackets, newlines and non-UTF8 bytes.
    let left = data.iter().position(|&b| b == b'(')?;
    let right = data.iter().rposition(|&b| b == b')')?;
    let name = data.get(left + 1..right)?;
    let mut fields = std::str::from_utf8(&data[right + 1..])
        .ok()?
        .split_ascii_whitespace();
    let user = fields.nth(11)?.parse::<u64>().ok()?;
    let sys = fields.next()?.parse::<u64>().ok()?;
    let start = fields.nth(6)?.parse::<u64>().ok()?;
    let pages = fields.nth(1)?.parse::<u64>().ok()?;
    if pages == 0 {
        return None;
    }
    let ticks = user.checked_add(sys)?;
    let kb = pages.checked_mul(4)?;
    write!(row, " {pid},{start},").ok()?;
    for &b in name.iter().take(32) {
        row.push(if b.is_ascii_alphanumeric() || b"_.-".contains(&b) {
            b as char
        } else {
            '_'
        });
    }
    write!(row, ",{ticks},{kb}").ok()
}

fn main() -> io::Result<()> {
    let data = fs::read_to_string("/proc/meminfo")?;
    let stat = fs::read_to_string("/proc/stat")?;
    let total = memory(&data, "MemTotal:").ok_or(io::ErrorKind::InvalidData)?;
    let available = memory(&data, "MemAvailable:").ok_or(io::ErrorKind::InvalidData)?;
    let (ticks, idle) = cpu(&stat).ok_or(io::ErrorKind::InvalidData)?;
    let mut row = String::with_capacity(4096);
    let this = process::id();
    for dir in fs::read_dir("/proc")?.flatten() {
        let Ok(pid) = dir.file_name().to_string_lossy().parse::<u32>() else {
            continue;
        };
        if pid == this {
            continue;
        }
        if let Ok(bytes) = fs::read(dir.path().join("stat")) {
            append_task(&mut row, &bytes, pid);
            if row.len() >= 16000 {
                break;
            }
        }
    }
    println!("POCKET_STATS {total} {available} {ticks} {idle}{row}");
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn guest_ticks_are_not_double_counted() {
        assert_eq!(cpu("cpu  1 2 3 4 5 6 7 8 9 10"), Some((36, 9)));
        assert_eq!(cpu("cpu 1 2"), None);
    }
    #[test]
    fn comm_does_not_shift_fields() {
        let mut row = String::new();
        append_task(
            &mut row,
            b"42 (x) a,\n) R 1 2 3 4 5 6 7 8 9 10 100 50 0 0 0 0 0 0 456 0 1024",
            42,
        )
        .unwrap();
        assert_eq!(row, " 42,456,x__a__,150,4096");
        assert!(append_task(&mut row, b"3 (short) R", 3).is_none());
    }
}
