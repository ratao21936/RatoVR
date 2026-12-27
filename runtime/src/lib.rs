//! Rato4VR, runtime OpenXR. Etapa 1: o carregador aceita a DLL e cria uma instância.
//! Ainda NÃO cria sessão nem desenha: jogos não rodam nesta versão.
#![allow(non_snake_case, clippy::missing_safety_doc)]
use std::ffi::{c_char, c_void, CStr};
use std::sync::atomic::{AtomicBool, Ordering};

type Res = i32;
const SUCCESS: Res = 0;
const EVENT_UNAVAILABLE: Res = 4;
const VALIDATION: Res = -1;
const INIT_FAILED: Res = -6;
const UNSUPPORTED: Res = -7;
const SIZE_INSUFFICIENT: Res = -11;
const HANDLE_INVALID: Res = -12;
const FORM_FACTOR_UNAVAILABLE: Res = -35;
const API_1_0: u64 = 1 << 48;
const INSTANCE: u64 = 0x5241_544F; // "RATO"
static ALIVE: AtomicBool = AtomicBool::new(false);

type VoidFn = Option<unsafe extern "system" fn()>;
type Gipa = unsafe extern "system" fn(u64, *const c_char, *mut VoidFn) -> Res;

#[repr(C)]
pub struct LoaderInfo {
    struct_type: u32, struct_version: u32, struct_size: usize,
    min_interface: u32, max_interface: u32, min_api: u64, max_api: u64,
}
#[repr(C)]
pub struct RuntimeRequest {
    struct_type: u32, struct_version: u32, struct_size: usize,
    interface_version: u32, api_version: u64, get_proc: Option<Gipa>,
}
#[repr(C)]
pub struct InstanceProperties { ty: u32, next: *mut c_void, runtime_version: u64, runtime_name: [u8; 128] }

#[no_mangle]
pub unsafe extern "system" fn xrNegotiateLoaderRuntimeInterface(info: *const LoaderInfo, req: *mut RuntimeRequest) -> Res {
    let (Some(info), Some(req)) = (info.as_ref(), req.as_mut()) else { return INIT_FAILED };
    if info.struct_type != 1 || req.struct_type != 3 || info.min_interface > 1 || info.max_interface < 1 {
        return INIT_FAILED;
    }
    req.interface_version = 1;
    req.api_version = API_1_0;
    req.get_proc = Some(xrGetInstanceProcAddr);
    SUCCESS
}

unsafe extern "system" fn xrGetInstanceProcAddr(instance: u64, name: *const c_char, out: *mut VoidFn) -> Res {
    if name.is_null() || out.is_null() { return VALIDATION; }
    *out = None;
    macro_rules! f {
        ($f:ident) => { Some(std::mem::transmute::<*const (), unsafe extern "system" fn()>($f as *const ())) };
    }
    let found: VoidFn = match CStr::from_ptr(name).to_bytes() {
        b"xrGetInstanceProcAddr" => f!(xrGetInstanceProcAddr),
        b"xrEnumerateInstanceExtensionProperties" => f!(xrEnumerateInstanceExtensionProperties),
        b"xrCreateInstance" => f!(xrCreateInstance),
        _ if instance != INSTANCE => return HANDLE_INVALID,
        b"xrDestroyInstance" => f!(xrDestroyInstance),
        b"xrGetInstanceProperties" => f!(xrGetInstanceProperties),
        b"xrGetSystem" => f!(xrGetSystem),
        b"xrPollEvent" => f!(xrPollEvent),
        _ => return UNSUPPORTED,
    };
    *out = found;
    SUCCESS
}

unsafe extern "system" fn xrEnumerateInstanceExtensionProperties(_layer: *const c_char, _capacity: u32, count: *mut u32, _props: *mut c_void) -> Res {
    if count.is_null() { return SIZE_INSUFFICIENT; }
    *count = 0; // nenhuma extensão (gráficos entram na etapa 2)
    SUCCESS
}

unsafe extern "system" fn xrCreateInstance(info: *const c_void, out: *mut u64) -> Res {
    if info.is_null() || out.is_null() { return VALIDATION; }
    if ALIVE.swap(true, Ordering::SeqCst) { return INIT_FAILED; }
    *out = INSTANCE;
    SUCCESS
}

unsafe extern "system" fn xrDestroyInstance(instance: u64) -> Res {
    if instance != INSTANCE { return HANDLE_INVALID; }
    ALIVE.store(false, Ordering::SeqCst);
    SUCCESS
}

unsafe extern "system" fn xrGetInstanceProperties(instance: u64, props: *mut InstanceProperties) -> Res {
    if instance != INSTANCE { return HANDLE_INVALID; }
    let Some(p) = props.as_mut() else { return VALIDATION };
    p.runtime_version = API_1_0;
    p.runtime_name = [0; 128];
    p.runtime_name[..7].copy_from_slice(b"Rato4VR");
    SUCCESS
}

unsafe extern "system" fn xrGetSystem(_i: u64, _info: *const c_void, _id: *mut u64) -> Res { FORM_FACTOR_UNAVAILABLE }
unsafe extern "system" fn xrPollEvent(_i: u64, _event: *mut c_void) -> Res { EVENT_UNAVAILABLE }

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loader_flow() {
        unsafe {
            let info = LoaderInfo { struct_type: 1, struct_version: 1, struct_size: std::mem::size_of::<LoaderInfo>(),
                min_interface: 1, max_interface: 1, min_api: API_1_0, max_api: API_1_0 };
            let mut req = RuntimeRequest { struct_type: 3, struct_version: 1, struct_size: std::mem::size_of::<RuntimeRequest>(),
                interface_version: 0, api_version: 0, get_proc: None };
            assert_eq!(xrNegotiateLoaderRuntimeInterface(&info, &mut req), SUCCESS);
            let mut f: VoidFn = None;
            assert_eq!(req.get_proc.unwrap()(0, c"xrCreateInstance".as_ptr(), &mut f), SUCCESS);
            let mut instance = 0;
            assert_eq!(xrCreateInstance((&info as *const LoaderInfo).cast(), &mut instance), SUCCESS);
            let mut p = InstanceProperties { ty: 32, next: std::ptr::null_mut(), runtime_version: 0, runtime_name: [0; 128] };
            assert_eq!(xrGetInstanceProperties(instance, &mut p), SUCCESS);
            assert!(p.runtime_name.starts_with(b"Rato4VR\0"));
            assert_eq!(xrDestroyInstance(instance), SUCCESS);
        }
    }
}
