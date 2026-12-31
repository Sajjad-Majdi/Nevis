//! The recogniser behind the JNI functions, kept free of JNI so a PC can run it too (examples/clip.rs).
//!
//! Callers hold numbers, never pointers: a number that was freed or never existed is an error, not a crash.

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};

use tinyasr::{DEFAULT_BEAM, Event, Models, Session, Transcription, Word};

/// A live session with the words it reported so far.
struct Live {
    // declared first: dropped before the models it borrows
    session: Session<'static>,
    committed: Vec<Word>,
    open: Vec<Word>,
    tail: Vec<Word>,
    shown: String,
    _models: Arc<Models>,
}

// SAFETY: a session is only ever used by the one call that has taken it out of the table, and the only thing in it that
// keeps it from being Send is the optional clock closure, which is never set here.
unsafe impl Send for Live {}

static NEXT: AtomicI64 = AtomicI64::new(1);
static MODELS: Mutex<BTreeMap<i64, Arc<Models>>> = Mutex::new(BTreeMap::new());
static LIVE: Mutex<BTreeMap<i64, Live>> = Mutex::new(BTreeMap::new());

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

fn models(h: i64) -> Result<Arc<Models>, String> {
    lock(&MODELS).get(&h).cloned().ok_or_else(|| format!("no recogniser {h}"))
}

pub fn load(asr: &str, vad: &str, threads: usize) -> Result<i64, String> {
    let mut m = Models::load_file(asr, vad)?;
    m.set_threads(threads);
    let h = NEXT.fetch_add(1, Ordering::Relaxed);
    lock(&MODELS).insert(h, Arc::new(m));
    Ok(h)
}

/// Sessions still running keep the models alive until they end.
pub fn free(h: i64) {
    lock(&MODELS).remove(&h);
}

/// A whole clip (16 kHz mono) in one language of the pack, with the full-context pass.
pub fn transcribe(h: i64, x: &[f32], lang: &str) -> Result<String, String> {
    let m = models(h)?;
    let mut t = Transcription::new(&m, lang, DEFAULT_BEAM)?;
    t.push(x);
    t.finish();
    let words: Vec<Word> = t.flatten().collect();
    Ok(join([&words[..]]))
}

pub fn start(h: i64, lang: &str) -> Result<i64, String> {
    let m = models(h)?;
    // SAFETY: the Arc kept beside the session owns the models at a fixed address and outlives it (field order).
    let fixed: &'static Models = unsafe { &*Arc::as_ptr(&m) };
    let session = Session::new(fixed, lang, tinyasr::Options { low_cpu: true, ..Default::default() })?;
    let s = NEXT.fetch_add(1, Ordering::Relaxed);
    lock(&LIVE).insert(s, Live { session, committed: Vec::new(), open: Vec::new(), tail: Vec::new(), shown: String::new(), _models: m });
    Ok(s)
}

fn take(s: i64) -> Result<Live, String> {
    lock(&LIVE).remove(&s).ok_or_else(|| format!("no session {s}"))
}

/// Feeds more audio. The text so far (final words, the open sentence, the newest guess), or None when it is the same.
pub fn push(s: i64, x: &[f32]) -> Result<Option<String>, String> {
    let mut l = take(s)?;
    let events = l.session.push(x);
    l.apply(events);
    let text = l.text();
    let new = (text != l.shown).then(|| {
        l.shown.clone_from(&text);
        text
    });
    lock(&LIVE).insert(s, l);
    Ok(new)
}

/// Ends the session and gives its final text.
pub fn finish(s: i64) -> Result<String, String> {
    let mut l = take(s)?;
    let events = l.session.finish();
    l.apply(events);
    l.open.clear();
    l.tail.clear();
    Ok(l.text())
}

/// Ends a session nobody wants the words of.
pub fn drop_session(s: i64) {
    let l = lock(&LIVE).remove(&s);
    drop(l);
}

impl Live {
    fn apply(&mut self, events: Vec<Event>) {
        for e in events {
            match e {
                Event::Commit(w) => {
                    self.committed.extend(w);
                    self.open.clear();
                    self.tail.clear();
                }
                Event::Replace(w) => self.committed = w,
                Event::Partial { open, tail } => {
                    self.open = open;
                    self.tail = tail;
                }
                Event::Eou { .. } => {}
            }
        }
    }

    fn text(&self) -> String {
        join([&self.committed[..], &self.open[..], &self.tail[..]])
    }
}

fn join<const N: usize>(parts: [&[Word]; N]) -> String {
    let mut s = String::new();
    for w in parts.into_iter().flatten() {
        if !s.is_empty() && !w.join {
            s.push(' ');
        }
        s.push_str(&w.text);
    }
    s
}
