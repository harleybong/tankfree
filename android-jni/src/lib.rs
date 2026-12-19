//! Ponte JNI do TankFree.
//!
//! Mesmo padrão dos outros apps: interface Android em Kotlin e
//! núcleo em Rust via NDK, com a fronteira em JSON. O núcleo é
//! sem estado nesta etapa, então não há sessão de longa vida.
//!
//! Lado Kotlin, em app.tankfree.RustCore:
//! ```kotlin
//! object RustCore {
//!     init { System.loadLibrary("tankfree") }
//!     @JvmStatic external fun nativeCommand(json: String): String?
//!     @JvmStatic external fun nativeVersion(): String?
//! }
//! ```

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

fn return_string(env: &JNIEnv, value: String) -> jstring {
    match env.new_string(value) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_app_tankfree_RustCore_nativeCommand(
    mut env: JNIEnv,
    _class: JClass,
    json: JString,
) -> jstring {
    let entrada: String = match env.get_string(&json) {
        Ok(s) => s.into(),
        Err(_) => {
            return return_string(
                &env,
                r#"{"ok":false,"error":"comando inválido vindo do Kotlin"}"#.to_string(),
            )
        }
    };
    let saida = std::panic::catch_unwind(move || tankfree_core::command(&entrada))
        .unwrap_or_else(|_| r#"{"ok":false,"error":"falha interna do núcleo"}"#.to_string());
    return_string(&env, saida)
}

#[no_mangle]
pub extern "system" fn Java_app_tankfree_RustCore_nativeVersion(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    return_string(&env, env!("CARGO_PKG_VERSION").to_string())
}
