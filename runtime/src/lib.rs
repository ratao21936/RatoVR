//! Rato4VR, runtime OpenXR. Etapa 2a: instância, headset estéreo e requisitos de D3D11.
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
        b"xrGetSystemProperties" => f!(xrGetSystemProperties),
        b"xrEnumerateViewConfigurations" => f!(xrEnumerateViewConfigurations),
        b"xrEnumerateViewConfigurationViews" => f!(xrEnumerateViewConfigurationViews),
        b"xrEnumerateEnvironmentBlendModes" => f!(xrEnumerateEnvironmentBlendModes),
        b"xrGetD3D11GraphicsRequirementsKHR" => f!(xrGetD3D11GraphicsRequirementsKHR),
        b"xrPollEvent" => f!(xrPollEvent),
        _ => return UNSUPPORTED,
    };
    *out = found;
    SUCCESS
}

#[repr(C)]
pub struct ExtensionProperties { ty: u32, next: *mut c_void, name: [u8; 128], version: u32 }

fn text<const N: usize>(s: &str) -> [u8; N] {
    let mut out = [0; N];
    out[..s.len()].copy_from_slice(s.as_bytes());
    out
}

unsafe extern "system" fn xrEnumerateInstanceExtensionProperties(_layer: *const c_char, capacity: u32, count: *mut u32, props: *mut ExtensionProperties) -> Res {
    if count.is_null() { return VALIDATION; }
    *count = 1;
    if capacity == 0 { return SUCCESS; }
    let Some(p) = props.as_mut() else { return VALIDATION };
    p.name = text("XR_KHR_D3D11_enable");
    p.version = 9;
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

const SYSTEM: u64 = 1;
const SYSTEM_INVALID: Res = -18;
const FORM_FACTOR_UNSUPPORTED: Res = -34;
const EYE_WIDTH: u32 = 640; // leve de propósito, para PCs fracos
const EYE_HEIGHT: u32 = 720;

#[repr(C)]
pub struct SystemGetInfo { ty: u32, next: *const c_void, form_factor: i32 }
#[repr(C)]
pub struct SystemProperties {
    ty: u32, next: *mut c_void, system_id: u64, vendor_id: u32, name: [u8; 256],
    max_height: u32, max_width: u32, max_layers: u32, orientation: u32, position: u32,
}
#[repr(C)]
#[derive(Clone, Copy)]
pub struct ViewConfigView {
    ty: u32, next: *mut c_void, width: u32, max_width: u32, height: u32, max_height: u32, samples: u32, max_samples: u32,
}
#[repr(C)]
pub struct D3D11Requirements { ty: u32, next: *mut c_void, luid_low: u32, luid_high: i32, min_feature_level: i32 }

fn check(instance: u64, system: u64) -> Res {
    if instance != INSTANCE { HANDLE_INVALID } else if system != SYSTEM { SYSTEM_INVALID } else { SUCCESS }
}

/// Padrão de duas chamadas do OpenXR para listas de um número.
unsafe fn one_value(value: i32, capacity: u32, count: *mut u32, out: *mut i32) -> Res {
    if count.is_null() { return VALIDATION; }
    *count = 1;
    if capacity == 0 { return SUCCESS; }
    if out.is_null() { return VALIDATION; }
    *out = value;
    SUCCESS
}

unsafe extern "system" fn xrGetSystem(instance: u64, info: *const SystemGetInfo, id: *mut u64) -> Res {
    if instance != INSTANCE { return HANDLE_INVALID; }
    let (Some(info), Some(id)) = (info.as_ref(), id.as_mut()) else { return VALIDATION };
    if info.form_factor != 1 { return FORM_FACTOR_UNSUPPORTED; }
    *id = SYSTEM;
    SUCCESS
}

unsafe extern "system" fn xrGetSystemProperties(instance: u64, system: u64, props: *mut SystemProperties) -> Res {
    let status = check(instance, system);
    if status != SUCCESS { return status; }
    let Some(p) = props.as_mut() else { return VALIDATION };
    p.system_id = SYSTEM;
    p.vendor_id = 0;
    p.name = text("Rato4VR (celular)");
    (p.max_width, p.max_height, p.max_layers) = (4096, 4096, 16);
    (p.orientation, p.position) = (1, 0);
    SUCCESS
}

unsafe extern "system" fn xrEnumerateViewConfigurations(instance: u64, system: u64, capacity: u32, count: *mut u32, out: *mut i32) -> Res {
    let status = check(instance, system);
    if status != SUCCESS { return status; }
    one_value(2, capacity, count, out) // estéreo
}

unsafe extern "system" fn xrEnumerateViewConfigurationViews(instance: u64, system: u64, kind: i32, capacity: u32, count: *mut u32, views: *mut ViewConfigView) -> Res {
    let status = check(instance, system);
    if status != SUCCESS { return status; }
    if kind != 2 || count.is_null() { return VALIDATION; }
    *count = 2;
    if capacity == 0 { return SUCCESS; }
    if capacity < 2 { return SIZE_INSUFFICIENT; }
    if views.is_null() { return VALIDATION; }
    for v in std::slice::from_raw_parts_mut(views, 2) {
        (v.width, v.height, v.samples) = (EYE_WIDTH, EYE_HEIGHT, 1);
        (v.max_width, v.max_height, v.max_samples) = (2048, 2048, 1);
    }
    SUCCESS
}

unsafe extern "system" fn xrEnumerateEnvironmentBlendModes(instance: u64, system: u64, _kind: i32, capacity: u32, count: *mut u32, out: *mut i32) -> Res {
    let status = check(instance, system);
    if status != SUCCESS { return status; }
    one_value(1, capacity, count, out) // opaco
}

fn adapter_luid() -> windows::core::Result<(u32, i32)> {
    use windows::Win32::Graphics::Dxgi::{CreateDXGIFactory1, IDXGIFactory1};
    unsafe {
        let factory: IDXGIFactory1 = CreateDXGIFactory1()?;
        let desc = factory.EnumAdapters1(0)?.GetDesc1()?;
        Ok((desc.AdapterLuid.LowPart, desc.AdapterLuid.HighPart))
    }
}

unsafe extern "system" fn xrGetD3D11GraphicsRequirementsKHR(instance: u64, system: u64, req: *mut D3D11Requirements) -> Res {
    let status = check(instance, system);
    if status != SUCCESS { return status; }
    let Some(r) = req.as_mut() else { return VALIDATION };
    let Ok((low, high)) = adapter_luid() else { return INIT_FAILED };
    (r.luid_low, r.luid_high) = (low, high);
    r.min_feature_level = 0xa000; // D3D 10.0
    SUCCESS
}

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
            let get = SystemGetInfo { ty: 4, next: std::ptr::null(), form_factor: 1 };
            let mut system = 0;
            assert_eq!(xrGetSystem(instance, &get, &mut system), SUCCESS);
            let mut count = 0;
            assert_eq!(xrEnumerateViewConfigurationViews(instance, system, 2, 0, &mut count, std::ptr::null_mut()), SUCCESS);
            assert_eq!(count, 2);
            let mut r = D3D11Requirements { ty: 1000027002, next: std::ptr::null_mut(), luid_low: 0, luid_high: 0, min_feature_level: 0 };
            assert_eq!(xrGetD3D11GraphicsRequirementsKHR(instance, system, &mut r), SUCCESS);
            assert_eq!(xrDestroyInstance(instance), SUCCESS);
        }
    }
}
