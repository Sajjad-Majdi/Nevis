//! PC check of the engine: `cargo run --release --offline --example clip -- <pack.tzf> <vad.onnx> <language> <clip.wav>...`
//! Prints each 16 kHz mono clip as the whole-clip pass and as a live session (100 ms pieces) heard it; WHOLE=1 leaves the
//! live session out.

use std::time::Instant;

use nevisear::engine;

fn wav(path: &str) -> Vec<f32> {
    let b = std::fs::read(path).expect("clip");
    assert_eq!(&b[0..4], b"RIFF", "{path}: not a WAV file");
    let (mut i, mut format) = (12, 0u16);
    while i + 8 <= b.len() {
        let n = u32::from_le_bytes(b[i + 4..i + 8].try_into().unwrap()) as usize;
        let body = &b[i + 8..(i + 8 + n).min(b.len())];
        match &b[i..i + 4] {
            b"fmt " => {
                format = u16::from_le_bytes([body[0], body[1]]);
                assert_eq!(u16::from_le_bytes([body[2], body[3]]), 1, "{path}: not mono");
                assert_eq!(u32::from_le_bytes(body[4..8].try_into().unwrap()), 16000, "{path}: not 16 kHz");
            }
            b"data" if format == 3 => return body.chunks_exact(4).map(|c| f32::from_le_bytes(c.try_into().unwrap())).collect(),
            b"data" => return body.chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0).collect(),
            _ => {}
        }
        i += 8 + n + (n & 1);
    }
    panic!("{path}: no audio");
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [pack, vad, lang, clips @ ..] = &args[..] else { panic!("usage: clip <pack.tzf> <vad.onnx> <language> <clip.wav>...") };
    let t = Instant::now();
    let h = engine::load(pack, vad, 2).expect("load");
    println!("load {} ms", t.elapsed().as_millis());
    for c in clips {
        let x = wav(c);
        let t = Instant::now();
        let whole = engine::transcribe(h, &x, lang).expect("transcribe");
        let whole_ms = t.elapsed().as_millis();
        if std::env::var_os("WHOLE").is_some() {
            println!("{} ({:.1} s)\n  whole {whole_ms} ms: {whole}\n  live  -: -", c.rsplit(['/', '\\']).next().unwrap(), x.len() as f32 / 16000.0);
            continue;
        }
        let s = engine::start(h, lang).expect("start");
        let mut partials = 0;
        for piece in x.chunks(1600) {
            partials += engine::push(s, piece).expect("push").is_some() as u32;
        }
        let t = Instant::now();
        let live = engine::finish(s).expect("finish");
        println!(
            "{} ({:.1} s)\n  whole {whole_ms} ms: {whole}\n  live  {partials} partials, finish {} ms: {live}",
            c.rsplit(['/', '\\']).next().unwrap(),
            x.len() as f32 / 16000.0,
            t.elapsed().as_millis()
        );
    }
    // a number that does not exist must be an error, never a crash
    println!("bad handle: {:?} / {:?}", engine::transcribe(999, &[0.0; 16000], lang), engine::finish(999));
    engine::free(h);
}
