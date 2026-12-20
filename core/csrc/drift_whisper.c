// Minimal C shim around whisper.cpp so Rust can call it without ABI-fragile
// struct-by-value bindings. Built together with whisper.cpp for Android arm64.
#include <stdio.h>
#include <string.h>
#include "whisper.h"

static struct whisper_context *g_ctx = NULL;
static char g_model[1024] = {0};

int dw_open(const char *model_path) {
    if (!model_path || !model_path[0]) return 0;
    if (g_ctx && strncmp(g_model, model_path, sizeof(g_model) - 1) == 0) return 1;
    if (g_ctx) {
        whisper_free(g_ctx);
        g_ctx = NULL;
        g_model[0] = 0;
    }
    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    g_ctx = whisper_init_from_file_with_params(model_path, cparams);
    if (!g_ctx) return 0;
    strncpy(g_model, model_path, sizeof(g_model) - 1);
    return 1;
}

int dw_transcribe(const float *samples, int n_samples, char *out_text, int out_cap,
                  float *out_conf, int *out_lang_id, const char *language) {
    if (!g_ctx || !samples || n_samples <= 0 || !out_text || out_cap <= 0) return -1;
    out_text[0] = 0;
    struct whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = 4;
    if (language && language[0]) {
        p.language = language;
    } else {
        // "" from the settings means auto-detect. language = NULL detects first and
        // then transcribes; detect_language = true would return right after detecting.
        p.language = NULL;
    }
    p.translate = false;
    p.no_context = true;
    p.no_timestamps = true;
    p.single_segment = false;
    p.print_special = false;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_timestamps = false;
    p.suppress_blank = true;
    p.suppress_nst = true;
    p.temperature = 0.0f;
    if (whisper_full(g_ctx, p, samples, n_samples) != 0) return -2;

    int n = whisper_full_n_segments(g_ctx);
    double prob_sum = 0.0;
    int tok_cnt = 0;
    size_t len = 0;
    for (int i = 0; i < n; i++) {
        const char *seg = whisper_full_get_segment_text(g_ctx, i);
        if (seg) {
            size_t sl = strlen(seg);
            if (len + sl + 1 < (size_t)out_cap) {
                memcpy(out_text + len, seg, sl);
                len += sl;
                out_text[len] = 0;
            }
        }
        int nt = whisper_full_n_tokens(g_ctx, i);
        for (int j = 0; j < nt; j++) {
            float tp = whisper_full_get_token_p(g_ctx, i, j);
            if (tp > 0.0f) {
                prob_sum += tp;
                tok_cnt++;
            }
        }
    }
    size_t start = 0;
    while (out_text[start] == ' ' || out_text[start] == '\t' || out_text[start] == '\n') start++;
    if (start > 0) memmove(out_text, out_text + start, len - start + 1);
    *out_conf = tok_cnt > 0 ? (float)(prob_sum / tok_cnt) : 0.0f;
    if (out_lang_id) *out_lang_id = whisper_full_lang_id(g_ctx);
    return 0;
}

const char *dw_lang(int lang_id) { return whisper_lang_str(lang_id); }
