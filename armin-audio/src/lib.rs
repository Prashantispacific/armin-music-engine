use std::panic::{self, AssertUnwindSafe};
use std::path::Path;

use bliss_audio::decoder::symphonia::SymphoniaDecoder;
use bliss_audio::decoder::Decoder as DecoderTrait;
use bliss_audio::FeaturesVersion;
use jni::objects::{JClass, JString};
use jni::sys::jfloatArray;
use jni::JNIEnv;

fn analyze_path_internal(path: &str) -> Option<Vec<f32>> {
    let song = SymphoniaDecoder::song_from_path(Path::new(path)).ok()?;
    let raw = song.analysis.as_arr1();
    let weights = FeaturesVersion::Version2.feature_weights();

    let mut weighted: Vec<f32> = raw
        .iter()
        .enumerate()
        .map(|(i, &val)| {
            let w = weights.get((i, i)).copied().unwrap_or(1.0).max(0.0).sqrt();
            val * w
        })
        .collect();

    if weighted.is_empty() || weighted.iter().any(|v| !v.is_finite()) {
        return None;
    }

    let norm_sq: f64 = weighted.iter().map(|&v| (v as f64) * (v as f64)).sum();
    let norm = norm_sq.sqrt();
    if !norm.is_finite() || norm < 1e-6 {
        return None;
    }

    for v in &mut weighted {
        *v = ((*v as f64) / norm) as f32;
    }

    Some(weighted)
}

#[no_mangle]
pub extern "system" fn Java_com_armin_music_data_audio_BlissAudioAnalyzer_nativeAnalyzeFile<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
) -> jfloatArray {
    let Ok(path_jstr) = env.get_string(&path) else {
        return std::ptr::null_mut();
    };
    let path_str: String = path_jstr.into();

    let result = panic::catch_unwind(AssertUnwindSafe(|| analyze_path_internal(&path_str)));
    let Ok(Some(features)) = result else {
        return std::ptr::null_mut();
    };

    let Ok(array) = env.new_float_array(features.len() as i32) else {
        return std::ptr::null_mut();
    };
    if env.set_float_array_region(&array, 0, &features).is_err() {
        return std::ptr::null_mut();
    }

    array.into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn missing_file_returns_none_without_panicking() {
        assert!(analyze_path_internal("/tmp/does_not_exist_armin.mp3").is_none());
    }
}
