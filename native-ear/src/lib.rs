//! libnevisear.so: the JNI face of [`engine`], for com.sm.nevis.NativeEar.
//!
//! The few JNI calls go straight through the JNIEnv function table (indices as in jni.h), so no crate is needed.
//! A call that fails writes a log line (tag «Nevis») and returns 0 or null; a panic writes one before the process
//! dies.

pub mod engine;

use std::ffi::{CString, c_void};
use std::sync::Once;

/// `JNIEnv *`: a pointer to a pointer to the table of functions.
type Env = *mut *const *const c_void;
type Obj = *mut c_void;

const NEW_STRING: usize = 163;
const GET_STRING_LENGTH: usize = 164;
const GET_STRING_CHARS: usize = 165;
const RELEASE_STRING_CHARS: usize = 166;
const GET_ARRAY_LENGTH: usize = 171;
const GET_FLOAT_ARRAY_REGION: usize = 205;

#[cfg(target_os = "android")]
#[link(name = "log")]
unsafe extern "C" {
    fn mallopt(option: i32, value: i32) -> i32;
    fn __android_log_write(priority: i32, tag: *const std::ffi::c_char, text: *const std::ffi::c_char) -> i32;
}

fn log(text: &str) {
    let text = CString::new(text.replace('\0', " ")).unwrap_or_default();
    #[cfg(target_os = "android")]
    unsafe {
        __android_log_write(6, c"Nevis".as_ptr(), text.as_ptr());
    }
    #[cfg(not(target_os = "android"))]
    eprintln!("Nevis: {}", text.to_string_lossy());
}

fn hook() {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| std::panic::set_hook(Box::new(|p| log(&format!("ear panic: {p}")))));
}

/// The function at `index` of the environment's table, as `F`.
unsafe fn func<F: Copy>(env: Env, index: usize) -> F {
    unsafe { std::mem::transmute_copy::<*const c_void, F>(&*(*env).add(index)) }
}

unsafe fn string(env: Env, s: Obj) -> Result<String, String> {
    if s.is_null() {
        return Err("null string".into());
    }
    unsafe {
        let length: extern "system" fn(Env, Obj) -> i32 = func(env, GET_STRING_LENGTH);
        let chars: extern "system" fn(Env, Obj, *mut u8) -> *const u16 = func(env, GET_STRING_CHARS);
        let release: extern "system" fn(Env, Obj, *const u16) = func(env, RELEASE_STRING_CHARS);
        let n = length(env, s) as usize;
        let p = chars(env, s, std::ptr::null_mut());
        if p.is_null() {
            return Err("string not readable".into());
        }
        let out = String::from_utf16_lossy(std::slice::from_raw_parts(p, n));
        release(env, s, p);
        Ok(out)
    }
}

unsafe fn new_string(env: Env, s: &str) -> Obj {
    let u: Vec<u16> = s.encode_utf16().collect();
    unsafe {
        let new: extern "system" fn(Env, *const u16, i32) -> Obj = func(env, NEW_STRING);
        new(env, u.as_ptr(), u.len() as i32)
    }
}

unsafe fn floats(env: Env, a: Obj) -> Result<Vec<f32>, String> {
    if a.is_null() {
        return Err("null audio".into());
    }
    unsafe {
        let length: extern "system" fn(Env, Obj) -> i32 = func(env, GET_ARRAY_LENGTH);
        let region: extern "system" fn(Env, Obj, i32, i32, *mut f32) = func(env, GET_FLOAT_ARRAY_REGION);
        let n = length(env, a).max(0);
        let mut out = vec![0f32; n as usize];
        region(env, a, 0, n, out.as_mut_ptr());
        Ok(out)
    }
}

fn or_log<T>(what: &str, r: Result<T, String>) -> Option<T> {
    r.map_err(|e| log(&format!("ear {what}: {e}"))).ok()
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_sm_nevis_NativeEar_load(env: Env, _this: Obj, model: Obj, vad: Obj, threads: i32) -> i64 {
    hook();
    let r = unsafe { string(env, model).and_then(|m| Ok((m, string(env, vad)?))) };
    or_log("load", r.and_then(|(m, v)| engine::load(&m, &v, threads.clamp(1, 8) as usize))).unwrap_or(0)
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_sm_nevis_NativeEar_transcribe(env: Env, _this: Obj, h: i64, samples: Obj, lang: Obj) -> Obj {
    hook();
    let r = unsafe { floats(env, samples).and_then(|x| Ok((x, string(env, lang)?))) }.and_then(|(x, l)| engine::transcribe(h, &x, &l));
    unsafe { new_string(env, &or_log("transcribe", r).unwrap_or_default()) }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_sm_nevis_NativeEar_start(env: Env, _this: Obj, h: i64, lang: Obj) -> i64 {
    hook();
    or_log("start", unsafe { string(env, lang) }.and_then(|l| engine::start(h, &l))).unwrap_or(0)
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_sm_nevis_NativeEar_push(env: Env, _this: Obj, s: i64, samples: Obj) -> Obj {
    hook();
    let r = unsafe { floats(env, samples) }.and_then(|x| engine::push(s, &x));
    match or_log("push", r).flatten() {
        Some(text) => unsafe { new_string(env, &text) },
        None => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_sm_nevis_NativeEar_finish(env: Env, _this: Obj, s: i64) -> Obj {
    hook();
    let text = or_log("finish", engine::finish(s)).unwrap_or_default();
    unsafe { new_string(env, &text) }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sm_nevis_NativeEar_drop(_env: Env, _this: Obj, s: i64) {
    hook();
    engine::drop_session(s);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sm_nevis_NativeEar_free(_env: Env, _this: Obj, h: i64) {
    hook();
    engine::free(h);
    // The allocator keeps freed pages for the next use; a button that only waits must be small.
    #[cfg(target_os = "android")]
    unsafe {
        mallopt(-101, 0); // M_PURGE
    }
}
