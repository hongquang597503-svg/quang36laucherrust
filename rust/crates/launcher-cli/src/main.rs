use launcher_core::auth::create_offline_profile;
use launcher_core::build_http_client;
use launcher_core::chip_detect::{analyze_snapshot, detect_host_snapshot, preset_snapshot};
use launcher_core::instance::InstanceManager;
use launcher_core::modrinth::{
    install_modrinth_project, install_mrpack, search_projects, ModrinthInstallRequest,
};
use launcher_core::mojang::{fetch_version_manifest, install_vanilla_version};
use launcher_core::runtime_pack::install_openjdk_arm64;
use std::env;
use std::path::PathBuf;

fn default_data_dir() -> PathBuf {
    env::var("QUANG36_DATA_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| {
            env::var("HOME")
                .map(|h| PathBuf::from(h).join(".quang36laucherrust"))
                .unwrap_or_else(|_| PathBuf::from("./.quang36laucherrust"))
        })
}

fn print_usage() {
    println!(
        "quang36laucherrust CLI (GPL-3.0)\n\
         Usage:\n\
         \tquang36-cli detect [--sim snapdragon-8-gen-3|snapdragon-8-elite|dimensity-9300|dimensity-8300|dimensity-7050]\n\
         \tquang36-cli search <query> [--type modpack|mod|shader] [--loader fabric|forge|neoforge] [--mc 1.21.1]\n\
         \tquang36-cli versions [--snapshots]\n\
         \tquang36-cli install-vanilla <version>\n\
         \tquang36-cli install-modpack <modrinth_slug>\n\
         \tquang36-cli install-jre <jre17|jre8>\n\
         \tquang36-cli instance create <name> <mc_version> [loader] [loader_version]\n\
         \tquang36-cli instance list\n\
         \tquang36-cli instance install-mrpack <instance_id> <path_to_mrpack>\n\
         \tquang36-cli instance mods <instance_id>\n\
         \tquang36-cli instance toggle-mod <instance_id> <filename>\n\
         \tquang36-cli instance launch-spec <instance_id> [--sim <preset>] [--user <name>]"
    );
}

#[tokio::main]
async fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    if args.is_empty() {
        print_usage();
        return;
    }

    let data_dir = default_data_dir();

    match args[0].as_str() {
        "detect" => {
            let sim_arg = find_flag(&args[1..], "--sim");
            let snap = if let Some(preset) = sim_arg {
                preset_snapshot(&preset).unwrap_or_else(|| {
                    eprintln!("Unknown preset: {preset}");
                    std::process::exit(1);
                })
            } else {
                detect_host_snapshot()
            };
            let profile = analyze_snapshot(snap);
            println!("{}", serde_json::to_string_pretty(&profile).unwrap());
        }
        "versions" => {
            let snapshots = args[1..].iter().any(|a| a == "--snapshots");
            let client = build_http_client().expect("http client");
            match fetch_version_manifest(&client).await {
                Ok(mut manifest) => {
                    if !snapshots {
                        manifest.versions.retain(|v| v.kind == "release");
                    }
                    println!(
                        "Latest release: {}, snapshot: {}",
                        manifest.latest.release, manifest.latest.snapshot
                    );
                    for v in manifest.versions.iter().take(15) {
                        println!("  - {:12} ({})", v.id, v.kind);
                    }
                }
                Err(e) => {
                    eprintln!("Error fetching versions: {e}");
                    std::process::exit(1);
                }
            }
        }
        "search" => {
            let Some(query) = args.get(1) else {
                eprintln!("Missing search query");
                std::process::exit(1);
            };
            let ptype = find_flag(&args[2..], "--type").unwrap_or_else(|| "modpack".into());
            let loader = find_flag(&args[2..], "--loader");
            let mc = find_flag(&args[2..], "--mc");
            let client = build_http_client().expect("http client");
            match search_projects(&client, query, &ptype, loader.as_deref(), mc.as_deref(), 10).await {
                Ok(resp) => {
                    println!("Found {} hits (showing {}):", resp.total_hits, resp.hits.len());
                    for hit in resp.hits {
                        println!(
                            "  - {} [{}] ({} downloads) -> {}",
                            hit.title, hit.slug, hit.downloads, hit.description
                        );
                    }
                }
                Err(e) => {
                    eprintln!("Search error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "install-vanilla" => {
            let Some(ver) = args.get(1) else {
                eprintln!("Missing version id");
                std::process::exit(1);
            };
            let client = build_http_client().expect("http client");
            let mgr = InstanceManager::new(&data_dir);
            match install_vanilla_version(&client, &mgr.shared_game_dir(), ver, |p| {
                if p.completed == p.total || p.completed % 25 == 0 {
                    println!("[{}/{}] {}", p.completed, p.total, p.current_item);
                }
            })
            .await
            {
                Ok(detail) => println!("Installed vanilla {} successfully!", detail.id),
                Err(e) => {
                    eprintln!("Install error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "install-modpack" => {
            let Some(slug) = args.get(1) else {
                eprintln!("Missing Modrinth modpack slug");
                std::process::exit(1);
            };
            let client = build_http_client().expect("http client");
            match install_modrinth_project(
                &client,
                ModrinthInstallRequest {
                    data_dir: &data_dir,
                    project_id_or_slug: slug,
                    project_type: "modpack",
                    target_instance_id: None,
                    loader: None,
                    mc_version: None,
                },
                |p| println!("[{}/{}] {}", p.completed, p.total, p.current_item),
            )
            .await
            {
                Ok(out) => println!("{}", serde_json::to_string_pretty(&out).unwrap()),
                Err(e) => {
                    eprintln!("Install modpack error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "install-jre" => {
            let kind = args.get(1).map(String::as_str).unwrap_or("jre17");
            let client = build_http_client().expect("http client");
            match install_openjdk_arm64(&client, &data_dir, kind, |p| {
                println!("[{}/{}] {}", p.completed, p.total, p.current_item);
            })
            .await
            {
                Ok(rep) => println!("{}", serde_json::to_string_pretty(&rep).unwrap()),
                Err(e) => {
                    eprintln!("Install JRE error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "instance" => handle_instance(&args[1..], data_dir).await,
        _ => print_usage(),
    }
}

async fn handle_instance(args: &[String], data_dir: PathBuf) {
    let mgr = InstanceManager::new(data_dir);
    let Some(sub) = args.first().map(String::as_str) else {
        print_usage();
        return;
    };

    match sub {
        "create" => {
            let (Some(name), Some(mc)) = (args.get(1), args.get(2)) else {
                eprintln!("Usage: instance create <name> <mc_version> [loader] [loader_version]");
                std::process::exit(1);
            };
            let loader = args.get(3).map(String::as_str).unwrap_or("vanilla");
            let lver = args.get(4).map(String::as_str).unwrap_or("");
            match mgr.create_instance(name, mc, loader, lver) {
                Ok(cfg) => println!("{}", serde_json::to_string_pretty(&cfg).unwrap()),
                Err(e) => {
                    eprintln!("Error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "list" => match mgr.list_instances() {
            Ok(list) => println!("{}", serde_json::to_string_pretty(&list).unwrap()),
            Err(e) => {
                eprintln!("Error: {e}");
                std::process::exit(1);
            }
        },
        "install-mrpack" => {
            let (Some(id), Some(path)) = (args.get(1), args.get(2)) else {
                eprintln!("Usage: instance install-mrpack <instance_id> <path>");
                std::process::exit(1);
            };
            let client = build_http_client().expect("http client");
            match install_mrpack(&client, &PathBuf::from(path), &mgr.instance_dir(id), |p| {
                println!("[{}/{}] {}", p.completed, p.total, p.current_item);
            })
            .await
            {
                Ok(rep) => println!("{}", serde_json::to_string_pretty(&rep).unwrap()),
                Err(e) => {
                    eprintln!("Error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "mods" => {
            let Some(id) = args.get(1) else {
                eprintln!("Usage: instance mods <instance_id>");
                std::process::exit(1);
            };
            match mgr.list_mods(id) {
                Ok(mods) => println!("{}", serde_json::to_string_pretty(&mods).unwrap()),
                Err(e) => {
                    eprintln!("Error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "toggle-mod" => {
            let (Some(id), Some(file)) = (args.get(1), args.get(2)) else {
                eprintln!("Usage: instance toggle-mod <instance_id> <filename>");
                std::process::exit(1);
            };
            match mgr.toggle_mod(id, file) {
                Ok(entry) => println!("{}", serde_json::to_string_pretty(&entry).unwrap()),
                Err(e) => {
                    eprintln!("Error: {e}");
                    std::process::exit(1);
                }
            }
        }
        "launch-spec" => {
            let Some(id) = args.get(1) else {
                eprintln!("Usage: instance launch-spec <instance_id> [--sim <preset>] [--user <name>]");
                std::process::exit(1);
            };
            let snap = if let Some(preset) = find_flag(&args[2..], "--sim") {
                preset_snapshot(&preset).unwrap_or_else(detect_host_snapshot)
            } else {
                detect_host_snapshot()
            };
            let profile = analyze_snapshot(snap);
            let username = find_flag(&args[2..], "--user").unwrap_or_else(|| "Quang36".into());
            let account = create_offline_profile(&username).expect("valid offline username");
            match mgr.build_launch_spec(id, &profile, &account) {
                Ok(spec) => println!("{}", serde_json::to_string_pretty(&spec).unwrap()),
                Err(e) => {
                    eprintln!("Error: {e}");
                    std::process::exit(1);
                }
            }
        }
        _ => print_usage(),
    }
}

fn find_flag(args: &[String], flag: &str) -> Option<String> {
    args.windows(2)
        .find(|w| w[0] == flag)
        .map(|w| w[1].clone())
}
