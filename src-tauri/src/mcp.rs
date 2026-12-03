//! «Conectar con tu IA»: registra el servidor MCP de Penké en los clientes de
//! IA instalados (Claude Desktop, Claude Code, Cursor). El servidor es el mismo
//! backend Java con otro punto de entrada, lanzado con el runtime embebido.

use serde::Serialize;
use serde_json::{json, Map, Value};
use std::path::{Path, PathBuf};

pub const CLASE_MCP: &str = "com.nekateklabs.penke.mcp.McpMain";
const NOMBRE: &str = "penke";

/// Cómo lanzar el MCP con esta instalación de Penké.
#[derive(Clone, Serialize)]
pub struct Lanzador {
    pub command: String,
    pub args: Vec<String>,
}

impl Lanzador {
    pub fn new(java: &str, jar: &Path) -> Self {
        Lanzador {
            command: java.to_string(),
            args: vec!["-cp".into(), jar.to_string_lossy().to_string(), CLASE_MCP.into()],
        }
    }

    fn entrada(&self) -> Value {
        json!({ "command": self.command, "args": self.args })
    }
}

/// Un cliente de IA y dónde guarda su configuración de servidores MCP.
#[derive(Serialize)]
pub struct Cliente {
    pub id: &'static str,
    pub nombre: &'static str,
    /// Se encontró el programa (su carpeta de configuración existe).
    pub instalado: bool,
    /// Ya tiene a Penké registrado con esta instalación.
    pub conectado: bool,
    pub archivos: Vec<String>,
}

#[derive(Serialize)]
pub struct Configuracion {
    pub lanzador: Lanzador,
    /// Bloque "mcpServers" listo para pegar en cualquier cliente.
    pub json: String,
    /// Comando para Claude Code.
    pub claude_code: String,
    /// Comando para Codex y la tabla equivalente de ~/.codex/config.toml.
    pub codex: String,
    pub toml: String,
    pub clientes: Vec<Cliente>,
}

/// Archivos de configuración de cada cliente, existan o no todavía.
fn archivos(id: &str) -> Vec<PathBuf> {
    let home = dirs::home_dir().unwrap_or_default();
    match id {
        "claude-desktop" => {
            let mut v = Vec::new();
            if let Some(cfg) = dirs::config_dir() {
                // %APPDATA%\Claude, ~/Library/Application Support/Claude o ~/.config/Claude
                v.push(cfg.join("Claude").join("claude_desktop_config.json"));
            }
            // Claude Desktop instalado desde la Microsoft Store (MSIX) guarda su
            // configuración virtualizada dentro de su paquete.
            #[cfg(target_os = "windows")]
            if let Some(local) = dirs::data_local_dir() {
                if let Ok(paquetes) = std::fs::read_dir(local.join("Packages")) {
                    for p in paquetes.flatten() {
                        let n = p.file_name().to_string_lossy().to_string();
                        if n.starts_with("Claude_") || n.starts_with("AnthropicPBC.Claude") {
                            v.push(p.path().join("LocalCache").join("Roaming").join("Claude")
                                .join("claude_desktop_config.json"));
                        }
                    }
                }
            }
            v
        }
        "claude-code" => vec![home.join(".claude.json")],
        "cursor" => vec![home.join(".cursor").join("mcp.json")],
        "codex" => {
            let base = std::env::var_os("CODEX_HOME").map(PathBuf::from).unwrap_or_else(|| home.join(".codex"));
            vec![base.join("config.toml")]
        }
        _ => vec![],
    }
}

/// Instalado = existe la carpeta de configuración (o el archivo, en Claude Code).
fn presentes(id: &str) -> Vec<PathBuf> {
    archivos(id)
        .into_iter()
        .filter(|a| if id == "claude-code" { a.is_file() } else { a.parent().map(|p| p.is_dir()).unwrap_or(false) })
        .collect()
}

// ── Codex: ~/.codex/config.toml, tabla [mcp_servers.penke] ──────────────────

const TABLA_CODEX: &str = "[mcp_servers.penke]";

fn toml_texto(s: &str) -> String {
    if !s.contains('\'') && !s.contains('\n') {
        format!("'{s}'") // literal: las barras de Windows no se escapan
    } else {
        format!("\"{}\"", s.replace('\\', "\\\\").replace('"', "\\\""))
    }
}

fn bloque_codex(l: &Lanzador) -> String {
    let args: Vec<String> = l.args.iter().map(|a| toml_texto(a)).collect();
    format!("{TABLA_CODEX}\ncommand = {}\nargs = [{}]\n", toml_texto(&l.command), args.join(", "))
}

/// Divide el TOML en (antes, tabla de Penké, después). La tabla va hasta la
/// siguiente cabecera que no sea una subtabla suya ([mcp_servers.penke.env]).
fn partes_codex(texto: &str) -> Option<(String, String, String)> {
    let lineas: Vec<&str> = texto.split_inclusive('\n').collect();
    let ini = lineas.iter().position(|l| l.trim() == TABLA_CODEX)?;
    let fin = lineas
        .iter()
        .enumerate()
        .skip(ini + 1)
        .find(|(_, l)| {
            let t = l.trim();
            t.starts_with('[') && !t.starts_with("[mcp_servers.penke.")
        })
        .map(|(i, _)| i)
        .unwrap_or(lineas.len());
    Some((lineas[..ini].concat(), lineas[ini..fin].concat(), lineas[fin..].concat()))
}

fn codex_misma(texto: &str, l: &Lanzador) -> bool {
    partes_codex(texto).map(|(_, t, _)| t.trim_end() == bloque_codex(l).trim_end()).unwrap_or(false)
}

fn codex_es_de_penke(texto: &str) -> bool {
    partes_codex(texto).map(|(_, t, _)| t.contains(CLASE_MCP)).unwrap_or(false)
}

fn conectar_codex(archivo: &Path, l: &Lanzador) -> Result<(), String> {
    let texto = if archivo.exists() {
        std::fs::read_to_string(archivo).map_err(|e| format!("No se pudo leer {}: {e}", archivo.display()))?
    } else {
        String::new()
    };
    let nuevo = match partes_codex(&texto) {
        Some((antes, _, despues)) => format!("{antes}{}{}{despues}", bloque_codex(l), if despues.is_empty() { "" } else { "\n" }),
        None => {
            let sep = if texto.is_empty() { "" } else if texto.ends_with("\n\n") { "" } else if texto.ends_with('\n') { "\n" } else { "\n\n" };
            format!("{texto}{sep}{}", bloque_codex(l))
        }
    };
    if archivo.exists() {
        let copia = archivo.with_extension("toml.antes-de-penke");
        if !copia.exists() {
            let _ = std::fs::copy(archivo, &copia);
        }
    }
    escribir_texto(archivo, &nuevo)
}

fn desconectar_codex(archivo: &Path) -> Result<(), String> {
    let Ok(texto) = std::fs::read_to_string(archivo) else { return Ok(()) };
    if !codex_es_de_penke(&texto) {
        return Ok(());
    }
    let (antes, _, despues) = partes_codex(&texto).expect("tabla");
    let antes = antes.trim_end_matches('\n');
    let despues = despues.trim_start_matches('\n');
    let nuevo = match (antes.is_empty(), despues.is_empty()) {
        (true, _) => despues.to_string(),
        (false, true) => format!("{antes}\n"),
        (false, false) => format!("{antes}\n\n{despues}"),
    };
    escribir_texto(archivo, &nuevo)
}

/// ¿Este archivo ya tiene a Penké con exactamente este lanzador?
fn conectado_en(archivo: &Path, l: &Lanzador) -> bool {
    if es_toml(archivo) {
        return std::fs::read_to_string(archivo).map(|t| codex_misma(&t, l)).unwrap_or(false);
    }
    leer(archivo).map(|v| misma(&v["mcpServers"][NOMBRE], l)).unwrap_or(false)
}

/// ¿Tiene a Penké, de esta u otra instalación?
fn tiene_penke(archivo: &Path) -> bool {
    if es_toml(archivo) {
        return std::fs::read_to_string(archivo).map(|t| codex_es_de_penke(&t)).unwrap_or(false);
    }
    leer(archivo).map(|v| es_de_penke(&v["mcpServers"][NOMBRE])).unwrap_or(false)
}

fn conectar_en(archivo: &Path, l: &Lanzador) -> Result<(), String> {
    if es_toml(archivo) { conectar_codex(archivo, l) } else { conectar_archivo(archivo, l) }
}

fn desconectar_en(archivo: &Path) -> Result<(), String> {
    if es_toml(archivo) { desconectar_codex(archivo) } else { desconectar_archivo(archivo) }
}

fn escribir_texto(archivo: &Path, texto: &str) -> Result<(), String> {
    if let Some(dir) = archivo.parent() {
        std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    }
    let tmp = archivo.with_extension("penke-tmp");
    std::fs::write(&tmp, texto).map_err(|e| format!("No se pudo escribir {}: {e}", archivo.display()))?;
    std::fs::rename(&tmp, archivo).map_err(|e| {
        let _ = std::fs::remove_file(&tmp);
        format!("No se pudo guardar {}: {e}", archivo.display())
    })
}

fn es_toml(archivo: &Path) -> bool {
    archivo.extension().map(|e| e == "toml").unwrap_or(false)
}

fn leer(archivo: &Path) -> Result<Value, String> {
    if !archivo.exists() {
        return Ok(json!({}));
    }
    let texto = std::fs::read_to_string(archivo).map_err(|e| format!("No se pudo leer {}: {e}", archivo.display()))?;
    if texto.trim().is_empty() {
        return Ok(json!({}));
    }
    let v: Value = serde_json::from_str(&texto)
        .map_err(|e| format!("{} no es JSON válido ({e}); revísalo antes de conectar.", archivo.display()))?;
    if v.is_object() { Ok(v) } else { Err(format!("{} no tiene el formato esperado.", archivo.display())) }
}

/// Escribe sin dejar el archivo a medias: temporal y luego reemplazo.
fn escribir(archivo: &Path, v: &Value) -> Result<(), String> {
    if let Some(dir) = archivo.parent() {
        std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    }
    let tmp = archivo.with_extension("json.penke-tmp");
    let texto = serde_json::to_string_pretty(v).map_err(|e| e.to_string())?;
    std::fs::write(&tmp, texto).map_err(|e| format!("No se pudo escribir {}: {e}", archivo.display()))?;
    std::fs::rename(&tmp, archivo).map_err(|e| {
        let _ = std::fs::remove_file(&tmp);
        format!("No se pudo guardar {}: {e}", archivo.display())
    })
}

fn servidores(v: &mut Value) -> &mut Map<String, Value> {
    let raiz = v.as_object_mut().expect("objeto");
    let s = raiz.entry("mcpServers").or_insert_with(|| json!({}));
    if !s.is_object() {
        *s = json!({});
    }
    s.as_object_mut().expect("objeto")
}

/// ¿La entrada es un MCP de Penké (de esta u otra instalación)?
fn es_de_penke(entrada: &Value) -> bool {
    entrada["args"].as_array().map(|a| a.iter().any(|x| x.as_str() == Some(CLASE_MCP))).unwrap_or(false)
}

fn misma(entrada: &Value, l: &Lanzador) -> bool {
    entrada["command"].as_str() == Some(l.command.as_str())
        && entrada["args"] == json!(l.args)
}

/// Registra Penké en un archivo; deja una copia del original la primera vez.
pub fn conectar_archivo(archivo: &Path, l: &Lanzador) -> Result<(), String> {
    let mut v = leer(archivo)?;
    if archivo.exists() {
        let copia = archivo.with_extension("json.antes-de-penke");
        if !copia.exists() {
            let _ = std::fs::copy(archivo, &copia);
        }
    }
    let s = servidores(&mut v);
    let mut entrada = s.get(NOMBRE).cloned().unwrap_or_else(|| json!({}));
    if !entrada.is_object() {
        entrada = json!({});
    }
    // Se conservan otros campos que el cliente haya agregado (env, type…)
    let obj = entrada.as_object_mut().expect("objeto");
    for (k, val) in l.entrada().as_object().expect("objeto") {
        obj.insert(k.clone(), val.clone());
    }
    if archivo.file_name().map(|n| n == ".claude.json").unwrap_or(false) {
        obj.insert("type".into(), json!("stdio"));
    }
    s.insert(NOMBRE.into(), entrada);
    escribir(archivo, &v)
}

pub fn desconectar_archivo(archivo: &Path) -> Result<(), String> {
    if !archivo.exists() {
        return Ok(());
    }
    let mut v = leer(archivo)?;
    let s = servidores(&mut v);
    if s.get(NOMBRE).map(es_de_penke).unwrap_or(false) {
        s.remove(NOMBRE);
        escribir(archivo, &v)?;
    }
    Ok(())
}

const CLIENTES: [(&str, &str); 4] = [
    ("claude-desktop", "Claude Desktop"),
    ("claude-code", "Claude Code"),
    ("codex", "Codex"),
    ("cursor", "Cursor"),
];

/// Si un cliente ya tiene a Penké con rutas viejas (otra versión o carpeta de
/// instalación), las actualiza. No agrega Penké donde no estaba.
#[cfg_attr(debug_assertions, allow(dead_code))]
pub fn refrescar(l: &Lanzador) {
    for (id, _) in CLIENTES {
        for archivo in presentes(id) {
            if tiene_penke(&archivo) && !conectado_en(&archivo, l) {
                if let Err(e) = conectar_en(&archivo, l) {
                    eprintln!("No se pudo actualizar Penké en {}: {e}", archivo.display());
                }
            }
        }
    }
}

fn comando(base: &str, l: &Lanzador) -> String {
    let mut c = format!("{base} -- \"{}\"", l.command);
    for a in &l.args {
        if a.contains(' ') { c.push_str(&format!(" \"{a}\"")) } else { c.push_str(&format!(" {a}")) }
    }
    c
}

pub fn configuracion(l: &Lanzador) -> Configuracion {
    let clientes = CLIENTES
        .into_iter()
        .map(|(id, nombre)| {
            let presentes = presentes(id);
            let conectado = !presentes.is_empty() && presentes.iter().all(|a| conectado_en(a, l));
            Cliente {
                id,
                nombre,
                instalado: !presentes.is_empty(),
                conectado,
                archivos: presentes.iter().map(|a| a.to_string_lossy().to_string()).collect(),
            }
        })
        .collect();
    let json = serde_json::to_string_pretty(&json!({ "mcpServers": { NOMBRE: l.entrada() } })).unwrap_or_default();
    Configuracion {
        lanzador: l.clone(),
        json,
        claude_code: comando(&format!("claude mcp add {NOMBRE} --scope user"), l),
        codex: comando(&format!("codex mcp add {NOMBRE}"), l),
        toml: bloque_codex(l),
        clientes,
    }
}

pub fn conectar(id: &str, l: &Lanzador) -> Result<(), String> {
    let destinos = presentes(id);
    if destinos.is_empty() {
        return Err("No se encontró ese programa en esta computadora.".into());
    }
    for a in destinos {
        conectar_en(&a, l)?;
    }
    Ok(())
}

pub fn desconectar(id: &str) -> Result<(), String> {
    for a in presentes(id) {
        desconectar_en(&a)?;
    }
    Ok(())
}
#[cfg(test)]
mod tests {
    use super::*;

    fn lanzador(dir: &str) -> Lanzador {
        Lanzador::new(&format!("{dir}\\runtime\\bin\\java.exe"), Path::new(&format!("{dir}\\penke-backend.jar")))
    }

    fn temporal(nombre: &str) -> PathBuf {
        let d = std::env::temp_dir().join(format!("penke-mcp-test-{}-{nombre}", std::process::id()));
        let _ = std::fs::remove_dir_all(&d);
        std::fs::create_dir_all(&d).unwrap();
        d
    }

    #[test]
    fn conecta_sin_tocar_los_otros_servidores() {
        let d = temporal("conecta");
        let a = d.join("claude_desktop_config.json");
        std::fs::write(&a, r#"{"mcpServers":{"otro":{"command":"x"}},"preferencias":{"tema":"oscuro"}}"#).unwrap();
        conectar_archivo(&a, &lanzador("C:\\Penke")).unwrap();

        let v: Value = serde_json::from_str(&std::fs::read_to_string(&a).unwrap()).unwrap();
        assert_eq!(v["mcpServers"]["otro"]["command"], "x");
        assert_eq!(v["preferencias"]["tema"], "oscuro");
        assert_eq!(v["mcpServers"]["penke"]["command"], "C:\\Penke\\runtime\\bin\\java.exe");
        assert_eq!(v["mcpServers"]["penke"]["args"][2], CLASE_MCP);
        assert!(d.join("claude_desktop_config.json.antes-de-penke").exists(), "Copia del original");
    }

    #[test]
    fn crea_el_archivo_si_no_existe_y_desconecta() {
        let d = temporal("crea");
        let a = d.join("sub").join("mcp.json");
        conectar_archivo(&a, &lanzador("C:\\Penke")).unwrap();
        assert!(misma(&leer(&a).unwrap()["mcpServers"]["penke"], &lanzador("C:\\Penke")));
        desconectar_archivo(&a).unwrap();
        assert!(leer(&a).unwrap()["mcpServers"].get("penke").is_none());
    }

    #[test]
    fn no_pisa_un_json_roto() {
        let d = temporal("roto");
        let a = d.join("mcp.json");
        std::fs::write(&a, "{ esto no es json").unwrap();
        assert!(conectar_archivo(&a, &lanzador("C:\\Penke")).is_err());
        assert_eq!(std::fs::read_to_string(&a).unwrap(), "{ esto no es json");
    }

    #[test]
    fn desconectar_no_borra_un_penke_ajeno() {
        let d = temporal("ajeno");
        let a = d.join("mcp.json");
        std::fs::write(&a, r#"{"mcpServers":{"penke":{"command":"otra-cosa"}}}"#).unwrap();
        desconectar_archivo(&a).unwrap();
        assert_eq!(leer(&a).unwrap()["mcpServers"]["penke"]["command"], "otra-cosa");
    }

    #[test]
    fn claude_code_lleva_tipo_stdio() {
        let d = temporal("code");
        let a = d.join(".claude.json");
        std::fs::write(&a, r#"{"numStartups":3,"mcpServers":{}}"#).unwrap();
        conectar_archivo(&a, &lanzador("C:\\Penke")).unwrap();
        let v = leer(&a).unwrap();
        assert_eq!(v["mcpServers"]["penke"]["type"], "stdio");
        assert_eq!(v["numStartups"], 3);
    }

    #[test]
    fn codex_agrega_reemplaza_y_quita_la_tabla() {
        let d = temporal("codex");
        let a = d.join("config.toml");
        std::fs::write(&a, "model = \"gpt-5\"\n\n[mcp_servers.otro]\ncommand = \"x\"\n").unwrap();
        conectar_codex(&a, &lanzador("C:\\Penke")).unwrap();
        let t = std::fs::read_to_string(&a).unwrap();
        assert!(t.starts_with("model = \"gpt-5\"\n\n[mcp_servers.otro]\ncommand = \"x\"\n"), "{t}");
        assert!(t.contains("[mcp_servers.penke]\ncommand = 'C:\\Penke\\runtime\\bin\\java.exe'"), "{t}");
        assert!(codex_misma(&t, &lanzador("C:\\Penke")));

        // Otra instalación: se reemplaza la tabla, sin duplicarla ni tocar lo demás
        conectar_codex(&a, &lanzador("D:\\Nueva")).unwrap();
        let t = std::fs::read_to_string(&a).unwrap();
        assert_eq!(t.matches("[mcp_servers.penke]").count(), 1, "{t}");
        assert!(codex_misma(&t, &lanzador("D:\\Nueva")));
        assert!(t.contains("[mcp_servers.otro]"));

        desconectar_codex(&a).unwrap();
        let t = std::fs::read_to_string(&a).unwrap();
        assert!(!t.contains("penke"), "{t}");
        assert!(t.contains("model = \"gpt-5\"") && t.contains("[mcp_servers.otro]"));
    }

    #[test]
    fn codex_conserva_lo_que_sigue_a_la_tabla() {
        let d = temporal("codex2");
        let a = d.join("config.toml");
        std::fs::write(&a, "[mcp_servers.penke]\ncommand = 'viejo'\nargs = ['com.nekateklabs.penke.mcp.McpMain']\n\n[mcp_servers.penke.env]\nX = '1'\n\n[perfil]\nmodelo = 'o3'\n").unwrap();
        conectar_codex(&a, &lanzador("C:\\Penke")).unwrap();
        let t = std::fs::read_to_string(&a).unwrap();
        assert!(t.contains("[perfil]\nmodelo = 'o3'"), "{t}");
        assert!(!t.contains("viejo"), "{t}");
    }
}