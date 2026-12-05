#include "llama.h"
#include <jni.h>
#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace {
    std::mutex g_mutex;
    llama_model * g_model = nullptr;
    std::string g_model_path;
    bool g_backend_ready = false;

    void append_utf8(std::string & output, std::uint32_t codepoint) {
        if (codepoint <= 0x7F) {
            output.push_back(static_cast<char>(codepoint));
        } else if (codepoint <= 0x7FF) {
            output.push_back(static_cast<char>(0xC0 | (codepoint >> 6)));
            output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
        } else if (codepoint <= 0xFFFF) {
            output.push_back(static_cast<char>(0xE0 | (codepoint >> 12)));
            output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
        } else {
            output.push_back(static_cast<char>(0xF0 | (codepoint >> 18)));
            output.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
        }
    }

    std::string from_java_string(JNIEnv * env, jstring value) {
        std::string output;
        const jsize length = env->GetStringLength(value);
        const jchar * chars = env->GetStringChars(value, nullptr);
        if (!chars) return output;
        for (jsize i = 0; i < length; ++i) {
            std::uint32_t codepoint = chars[i];
            if (codepoint >= 0xD800 && codepoint <= 0xDBFF) {
                if (i + 1 < length && chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
                    codepoint = 0x10000 + ((codepoint - 0xD800) << 10) + (chars[++i] - 0xDC00);
                } else {
                    codepoint = 0xFFFD;
                }
            } else if (codepoint >= 0xDC00 && codepoint <= 0xDFFF) {
                codepoint = 0xFFFD;
            }
            append_utf8(output, codepoint);
        }
        env->ReleaseStringChars(value, chars);
        return output;
    }

    jstring to_java_string(JNIEnv * env, const std::string & value) {
        std::vector<jchar> output;
        for (std::size_t i = 0; i < value.size();) {
            const auto first = static_cast<unsigned char>(value[i]);
            std::uint32_t codepoint = 0xFFFD;
            std::size_t length = 1;
            if (first <= 0x7F) {
                codepoint = first;
            } else if (first >= 0xC2 && first <= 0xDF && i + 1 < value.size()) {
                const auto second = static_cast<unsigned char>(value[i + 1]);
                if ((second & 0xC0) == 0x80) {
                    codepoint = ((first & 0x1F) << 6) | (second & 0x3F);
                    length = 2;
                }
            } else if (first >= 0xE0 && first <= 0xEF && i + 2 < value.size()) {
                const auto second = static_cast<unsigned char>(value[i + 1]);
                const auto third = static_cast<unsigned char>(value[i + 2]);
                if ((second & 0xC0) == 0x80 && (third & 0xC0) == 0x80 &&
                    (first != 0xE0 || second >= 0xA0) &&
                    (first != 0xED || second < 0xA0)) {
                    codepoint = ((first & 0x0F) << 12) | ((second & 0x3F) << 6) | (third & 0x3F);
                    length = 3;
                }
            } else if (first >= 0xF0 && first <= 0xF4 && i + 3 < value.size()) {
                const auto second = static_cast<unsigned char>(value[i + 1]);
                const auto third = static_cast<unsigned char>(value[i + 2]);
                const auto fourth = static_cast<unsigned char>(value[i + 3]);
                if ((second & 0xC0) == 0x80 && (third & 0xC0) == 0x80 &&
                    (fourth & 0xC0) == 0x80 &&
                    (first != 0xF0 || second >= 0x90) &&
                    (first != 0xF4 || second <= 0x8F)) {
                    codepoint = ((first & 0x07) << 18) | ((second & 0x3F) << 12) |
                        ((third & 0x3F) << 6) | (fourth & 0x3F);
                    length = 4;
                }
            }
            i += length;
            if (codepoint <= 0xFFFF) {
                output.push_back(static_cast<jchar>(codepoint));
            } else {
                codepoint -= 0x10000;
                output.push_back(static_cast<jchar>(0xD800 + (codepoint >> 10)));
                output.push_back(static_cast<jchar>(0xDC00 + (codepoint & 0x3FF)));
            }
        }
        return env->NewString(output.empty() ? nullptr : output.data(), static_cast<jsize>(output.size()));
    }

    void set_batch(llama_batch_ext * batch, const llama_token * tokens, int32_t count, llama_pos start) {
        llama_batch_ext_clear(batch);
        for (int32_t i = 0; i < count; ++i) {
            const int32_t index = llama_batch_ext_add_token(batch, 0, tokens[i]);
            const llama_pos position = start + i;
            llama_batch_ext_set_pos(batch, index, &position);
        }
        llama_batch_ext_set_output_logits(batch, count - 1, true);
    }

    std::string generate(const std::string & path, const std::string & prompt, int max_tokens, int threads) {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_backend_ready) {
            llama_backend_init();
            g_backend_ready = true;
        }
        if (g_model == nullptr || g_model_path != path) {
            if (g_model) llama_model_free(g_model);
            g_model = nullptr;
            g_model_path.clear();
            auto model_params = llama_model_default_params();
            model_params.n_gpu_layers = 0;
            g_model = llama_model_load_from_file(path.c_str(), model_params);
            if (!g_model) return "AI Core error: unable to load the selected GGUF model.";
            g_model_path = path;
        }

        const llama_vocab * vocab = llama_model_get_vocab(g_model);
        const int32_t needed = -llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
        if (needed <= 0 || needed > 1800) return "AI Core error: prompt is empty or exceeds the 1,800-token safety limit.";
        std::vector<llama_token> prompt_tokens(static_cast<size_t>(needed));
        if (llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), prompt_tokens.data(), needed, true, true) < 0) {
            return "AI Core error: prompt tokenization failed.";
        }

        // Keep prompt plus generated tokens within the configured context window.
        const int limit = std::min(std::clamp(max_tokens, 1, 256), 2048 - needed);
        auto context_params = llama_context_default_params();
        context_params.n_ctx = 2048;
        context_params.n_batch = static_cast<uint32_t>(std::max<int32_t>(1, needed));
        context_params.n_threads = std::max(1, threads);
        context_params.n_threads_batch = std::max(1, threads);
        llama_context * context = llama_init_from_model(g_model, context_params);
        if (!context) return "AI Core error: could not create the inference context.";

        llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
        if (!sampler) {
            llama_free(context);
            return "AI Core error: could not initialize text sampling.";
        }
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.75f));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

        llama_batch_ext * batch = llama_batch_ext_init(context);
        if (!batch) {
            llama_sampler_free(sampler);
            llama_free(context);
            return "AI Core error: could not allocate the inference batch.";
        }

        int32_t batch_tokens = needed;
        set_batch(batch, prompt_tokens.data(), needed, 0);
        std::string output;
        bool failed = false;
        for (int32_t position = 0; position + batch_tokens < needed + limit;) {
            if (llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
                failed = true;
                break;
            }
            position += batch_tokens;
            const llama_token token = llama_sampler_sample(sampler, context, -1);
            if (llama_vocab_is_eog(vocab, token)) break;
            char piece[256];
            const int piece_size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
            if (piece_size < 0) {
                failed = true;
                break;
            }
            output.append(piece, static_cast<size_t>(piece_size));
            set_batch(batch, &token, 1, position);
            batch_tokens = 1;
        }

        llama_batch_ext_free(batch);
        llama_sampler_free(sampler);
        llama_free(context);
        if (failed) return "AI Core error: inference stopped because the model returned an error.";
        return output.empty() ? "The model returned no text. Try a different prompt." : output;
    }
}

extern "C" {
    const char* twizted_engine_version() { return "TwiztedCore-1.1"; }

    JNIEXPORT void JNICALL
    Java_com_twizted_studio_MainActivity_nativeReleaseModel(JNIEnv *, jobject) {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (g_model) llama_model_free(g_model);
        g_model = nullptr;
        g_model_path.clear();
    }

    JNIEXPORT jstring JNICALL
    Java_com_twizted_studio_MainActivity_nativeGenerate(JNIEnv * env, jobject, jstring model_path,
                                                         jstring prompt, jint max_tokens, jint threads) {
        if (!model_path || !prompt) return env->NewStringUTF("AI Core error: model and prompt are required.");
        const std::string path_text = from_java_string(env, model_path);
        if (env->ExceptionCheck()) return nullptr;
        const std::string prompt_text = from_java_string(env, prompt);
        if (env->ExceptionCheck()) return nullptr;
        const std::string result = generate(path_text, prompt_text, max_tokens, threads);
        return to_java_string(env, result);
    }
}
