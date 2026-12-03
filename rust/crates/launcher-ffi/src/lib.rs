use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use launcher_core::auth::{create_offline_profile, AccountKind, AccountProfile};
use launcher_core::build_http_client;
use launcher_core::chip_detect::{analyze_snapshot, detect_host_snapshot, HardwareSnapshot};
use launcher_core::fabric::install_fabric_profile;
use launcher_core::instance::InstanceManager;
use launcher_core::modrinth::{
    install_full_perf_and_shader_pack, install_modrinth_project, install_mrpack, search_projects,
    ModrinthInstallRequest,
};
use launcher_core::mojang::{ensure_vanilla_installed, fetch_version_manifest, install_vanilla_version};
use launcher_core::runtime_pack::{import_runtime_archive, install_openjdk_arm64};
use serde::Serialize;
use std::path::Path;
use std::sync::{Arc, OnceLock};
use tokio::runtime::Runtime;

static TOKIO_RT: OnceLock<Runtime> = OnceLock::new();

fn runtime() -> &'static Runtime {
    TOKIO_RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(4)
            .build()
            .expect("Failed to initialize Tokio runtime")
    })
}

#[derive(Serialize)]
struct Envelope<T: Serialize> {
    ok: bool,
    data: Option<T>,
    error: Option<String>,
}

fn ok_json<T: Serialize>(data: T) -> String {
    serde_json::to_string(&Envelope {
        ok: true,
        data: Some(data),
        error: None,
    })
    .unwrap_or_else(|e| err_json(&e.to_string()))
}

fn err_json(msg: &str) -> String {
    serde_json::to_string(&Envelope::<serde_json::Value> {
        ok: false,
        data: None,
        error: Some(msg.to_string()),
    })
    .unwrap_or_else(|_| r#"{"ok":false,"data":null,"error":"serialization error"}"#.to_string())
}

fn to_jstring(env: &mut JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get_str(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("Invalid JNI string: {e}"))
}

fn guarded_json<F>(env: &mut JNIEnv, f: F) -> jstring
where
    F: FnOnce(&mut JNIEnv) -> Result<String, String> + std::panic::UnwindSafe,
{
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(env)));
    match result {
        Ok(Ok(json)) => to_jstring(env, &json),
        Ok(Err(msg)) => to_jstring(env, &err_json(&msg)),
        Err(_) => to_jstring(env, &err_json("Native Rust panic intercepted")),
    }
}

fn make_progress_notifier(
    env: &mut JNIEnv,
    callback: JObject,
    stage: &'static str,
) -> Result<impl Fn(launcher_core::download::DownloadProgress) + Send + Sync + 'static, String> {
    let jvm: Arc<JavaVM> = Arc::new(
        env.get_java_vm()
            .map_err(|e| format!("get_java_vm failed: {e}"))?,
    );
    let global_cb: Arc<GlobalRef> = Arc::new(
        env.new_global_ref(callback)
            .map_err(|e| format!("new_global_ref failed: {e}"))?,
    );

    Ok(move |p: launcher_core::download::DownloadProgress| {
        if let Ok(mut thread_env) = jvm.attach_current_thread() {
            if let (Ok(jstage), Ok(jmsg)) = (
                thread_env.new_string(stage),
                thread_env.new_string(&p.current_item),
            ) {
                let _ = thread_env.call_method(
                    global_cb.as_obj(),
                    "onProgress",
                    "(Ljava/lang/String;IILjava/lang/String;)V",
                    &[
                        JValue::Object(&jstage),
                        JValue::Int(p.completed as jint),
                        JValue::Int(p.total as jint),
                        JValue::Object(&jmsg),
                    ],
                );
            }
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        std::fs::create_dir_all(Path::new(&dir).join("instances"))
            .map_err(|e| format!("create_dir_all failed: {e}"))?;
        std::fs::create_dir_all(Path::new(&dir).join("minecraft"))
            .map_err(|e| format!("create_dir_all failed: {e}"))?;
        let _ = runtime();
        Ok(ok_json(serde_json::json!({ "initialized": true, "data_dir": dir })))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeDetectHardware(
    mut env: JNIEnv,
    _class: JClass,
    soc_model: JString,
    hardware: JString,
    gl_renderer: JString,
    total_ram_mb: jlong,
    cpu_cores: jint,
) -> jstring {
    guarded_json(&mut env, |env| {
        let mut snap = detect_host_snapshot();
        let soc = get_str(env, &soc_model)?;
        let hw = get_str(env, &hardware)?;
        let gl = get_str(env, &gl_renderer)?;

        if !soc.trim().is_empty() {
            snap.soc_model = soc;
        }
        if !hw.trim().is_empty() {
            snap.hardware = hw;
        }
        if !gl.trim().is_empty() {
            snap.gl_renderer = gl;
        }
        if total_ram_mb > 0 {
            snap.total_ram_mb = total_ram_mb as u64;
        }
        if cpu_cores > 0 {
            snap.cpu_cores = cpu_cores as u32;
        }

        let profile = analyze_snapshot(snap);
        Ok(ok_json(profile))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeSearchModrinth(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    project_type: JString,
    loader: JString,
    mc_version: JString,
    limit: jint,
) -> jstring {
    guarded_json(&mut env, |env| {
        let q = get_str(env, &query)?;
        let ptype = get_str(env, &project_type)?;
        let ldr = get_str(env, &loader)?;
        let mc = get_str(env, &mc_version)?;

        let client = build_http_client().map_err(|e| e.to_string())?;
        let res = runtime()
            .block_on(search_projects(
                &client,
                &q,
                &ptype,
                Some(ldr.as_str()),
                Some(mc.as_str()),
                limit.max(1) as u32,
            ))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(res))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeListMinecraftVersions(
    mut env: JNIEnv,
    _class: JClass,
    include_snapshots: jboolean,
) -> jstring {
    guarded_json(&mut env, |_| {
        let client = build_http_client().map_err(|e| e.to_string())?;
        let mut manifest = runtime()
            .block_on(fetch_version_manifest(&client))
            .map_err(|e| e.to_string())?;
        if include_snapshots != JNI_TRUE {
            manifest.versions.retain(|v| v.kind == "release");
        }
        Ok(ok_json(manifest))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeListInstances(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let mgr = InstanceManager::new(dir);
        let list = mgr.list_instances().map_err(|e| e.to_string())?;
        Ok(ok_json(list))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeCreateInstance(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    name: JString,
    mc_version: JString,
    loader: JString,
    loader_version: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let n = get_str(env, &name)?;
        let mc = get_str(env, &mc_version)?;
        let ldr = get_str(env, &loader)?;
        let lver = get_str(env, &loader_version)?;

        let mgr = InstanceManager::new(dir);
        let cfg = mgr
            .create_instance(&n, &mc, &ldr, &lver)
            .map_err(|e| e.to_string())?;
        Ok(ok_json(cfg))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallVanillaVersion(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    version_id: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let ver = get_str(env, &version_id)?;
        let notifier = make_progress_notifier(env, callback, "vanilla")?;
        let client = build_http_client().map_err(|e| e.to_string())?;
        let mgr = InstanceManager::new(dir);

        let detail = runtime()
            .block_on(install_vanilla_version(
                &client,
                &mgr.shared_game_dir(),
                &ver,
                notifier,
            ))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(detail))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallMrpack(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    mrpack_path: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst_id = get_str(env, &instance_id)?;
        let pack_path = get_str(env, &mrpack_path)?;
        let notifier = make_progress_notifier(env, callback, "modpack")?;
        let client = build_http_client().map_err(|e| e.to_string())?;
        let mgr = InstanceManager::new(&dir);

        let report = runtime()
            .block_on(install_mrpack(
                &client,
                Path::new(&pack_path),
                &mgr.instance_dir(&inst_id),
                notifier,
            ))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(report))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallModrinthProject(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    project_slug: JString,
    project_type: JString,
    target_instance_id: JString,
    loader: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let slug = get_str(env, &project_slug)?;
        let ptype = get_str(env, &project_type)?;
        let inst_id = get_str(env, &target_instance_id)?;
        let ldr = get_str(env, &loader)?;

        let notifier = make_progress_notifier(env, callback, "modrinth")?;
        let client = build_http_client().map_err(|e| e.to_string())?;

        let target_opt = if inst_id.trim().is_empty() {
            None
        } else {
            Some(inst_id.as_str())
        };
        let loader_opt = if ldr.trim().is_empty() || ldr == "any" {
            None
        } else {
            Some(ldr.as_str())
        };

        let outcome = runtime()
            .block_on(install_modrinth_project(
                &client,
                ModrinthInstallRequest {
                    data_dir: Path::new(&dir),
                    project_id_or_slug: &slug,
                    project_type: &ptype,
                    target_instance_id: target_opt,
                    loader: loader_opt,
                    mc_version: None,
                },
                notifier,
            ))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(outcome))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeListInstanceMods(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let mgr = InstanceManager::new(dir);
        let mods = mgr.list_mods(&inst).map_err(|e| e.to_string())?;
        Ok(ok_json(mods))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeToggleInstanceMod(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    filename: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let file = get_str(env, &filename)?;
        let mgr = InstanceManager::new(dir);
        let entry = mgr.toggle_mod(&inst, &file).map_err(|e| e.to_string())?;
        Ok(ok_json(entry))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeCreateOfflineProfile(
    mut env: JNIEnv,
    _class: JClass,
    username: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let user = get_str(env, &username)?;
        let prof = create_offline_profile(&user).map_err(|e| e.to_string())?;
        Ok(ok_json(prof))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeBuildLaunchSpec(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    soc_model: JString,
    hardware: JString,
    gl_renderer: JString,
    total_ram_mb: jlong,
    cpu_cores: jint,
    username: JString,
    uuid: JString,
    access_token: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let soc = get_str(env, &soc_model)?;
        let hw = get_str(env, &hardware)?;
        let gl = get_str(env, &gl_renderer)?;
        let uname = get_str(env, &username)?;
        let uid = get_str(env, &uuid)?;
        let token = get_str(env, &access_token)?;

        let mut snap: HardwareSnapshot = detect_host_snapshot();
        if !soc.trim().is_empty() {
            snap.soc_model = soc;
        }
        if !hw.trim().is_empty() {
            snap.hardware = hw;
        }
        if !gl.trim().is_empty() {
            snap.gl_renderer = gl;
        }
        if total_ram_mb > 0 {
            snap.total_ram_mb = total_ram_mb as u64;
        }
        if cpu_cores > 0 {
            snap.cpu_cores = cpu_cores as u32;
        }
        let profile = analyze_snapshot(snap);

        let account = AccountProfile {
            kind: if token == "0" {
                AccountKind::Offline
            } else {
                AccountKind::Microsoft
            },
            username: uname,
            uuid: uid,
            access_token: token,
            refresh_token: None,
        };

        let mgr = InstanceManager::new(dir);
        let spec = mgr
            .build_launch_spec(&inst, &profile, &account)
            .map_err(|e| e.to_string())?;
        Ok(ok_json(spec))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallFabric(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    mc_version: JString,
    loader_version: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let mc = get_str(env, &mc_version)?;
        let ldr = get_str(env, &loader_version)?;
        let notifier = Arc::new(make_progress_notifier(env, callback, "fabric")?);
        let client = build_http_client().map_err(|e| e.to_string())?;
        let mgr = InstanceManager::new(dir);
        let ldr_opt = if ldr.trim().is_empty() {
            None
        } else {
            Some(ldr.as_str())
        };
        let n_vanilla = notifier.clone();
        let n_fabric = notifier.clone();
        let rep = runtime()
            .block_on(async {
                ensure_vanilla_installed(&client, &mgr.shared_game_dir(), &mc, move |p| n_vanilla(p)).await?;
                install_fabric_profile(&client, &mgr.shared_game_dir(), &mc, ldr_opt, move |p| n_fabric(p)).await
            })
            .map_err(|e| e.to_string())?;
        Ok(ok_json(rep))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallFullPackAndShader(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    mc_version: JString,
    shader_slug: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let mc = get_str(env, &mc_version)?;
        let shader = get_str(env, &shader_slug)?;
        let notifier = make_progress_notifier(env, callback, "full_pack")?;
        let client = build_http_client().map_err(|e| e.to_string())?;
        let inst_opt = if inst.trim().is_empty() {
            None
        } else {
            Some(inst.as_str())
        };
        let out = runtime()
            .block_on(install_full_perf_and_shader_pack(
                &client,
                Path::new(&dir),
                inst_opt,
                &mc,
                &shader,
                notifier,
            ))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(out))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeInstallOpenJdkArm64(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    jre_kind: JString,
    callback: JObject,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let kind = get_str(env, &jre_kind)?;
        let notifier = make_progress_notifier(env, callback, "runtime")?;
        let client = build_http_client().map_err(|e| e.to_string())?;
        let rep = runtime()
            .block_on(install_openjdk_arm64(&client, Path::new(&dir), &kind, notifier))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(rep))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeImportRuntimeArchive(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    archive_path: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let arch = get_str(env, &archive_path)?;
        let rep = import_runtime_archive(Path::new(&arch), Path::new(&dir))
            .map_err(|e| e.to_string())?;
        Ok(ok_json(rep))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeListInstancePacks(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    subdir: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let sub = get_str(env, &subdir)?;
        let mgr = InstanceManager::new(dir);
        let packs = mgr.list_packs(&inst, &sub).map_err(|e| e.to_string())?;
        Ok(ok_json(packs))
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_quang36_laucherrust_bridge_RustBridge_nativeDeleteInstancePack(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    instance_id: JString,
    subdir: JString,
    filename: JString,
) -> jstring {
    guarded_json(&mut env, |env| {
        let dir = get_str(env, &data_dir)?;
        let inst = get_str(env, &instance_id)?;
        let sub = get_str(env, &subdir)?;
        let file = get_str(env, &filename)?;
        let mgr = InstanceManager::new(dir);
        mgr.delete_pack(&inst, &sub, &file)
            .map_err(|e| e.to_string())?;
        Ok(ok_json(serde_json::json!({ "deleted": file })))
    })
}
