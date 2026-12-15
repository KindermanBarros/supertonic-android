#include <jni.h>
#include <llama.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <limits>
#include <android/log.h>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include <stdexcept>

namespace {
std::mutex lock;
std::atomic_bool cancelled{false};
std::once_flag backend;
std::string str(JNIEnv *env, jstring value) {
    const char *raw = env->GetStringUTFChars(value, nullptr);
    if (!raw) throw std::runtime_error("Cannot read input");
    std::string result(raw);
    env->ReleaseStringUTFChars(value, raw);
    return result;
}
void fail(JNIEnv *env, const char *message) {
    auto cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, message);
}
}
extern "C" JNIEXPORT void JNICALL
Java_com_brahmadeo_supertonic_tts_orpheus_OrpheusNative_cancel(JNIEnv *, jobject) {
    cancelled.store(true);
}
extern "C" JNIEXPORT jintArray JNICALL
Java_com_brahmadeo_supertonic_tts_orpheus_OrpheusNative_generate(JNIEnv *env, jobject, jstring path, jstring prompt, jint maxTokens) {
    std::lock_guard<std::mutex> guard(lock);
    try {
        cancelled.store(false);
        std::call_once(backend, [] { llama_backend_init(); });
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.use_mmap = true;
        const auto modelPath = str(env, path);
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(llama_model_load_from_file(modelPath.c_str(), mp), llama_model_free);
        if (!model) throw std::runtime_error("Cannot load GGUF");
        auto cp = llama_context_default_params();
        cp.n_ctx = 2048;
        cp.n_batch = 512;
        cp.n_threads = 3;
        cp.n_threads_batch = 3;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model.get(), cp), llama_free);
        if (!ctx) throw std::runtime_error("Cannot allocate Orpheus context");
        const auto *vocab = llama_model_get_vocab(model.get());
        const int vocabSize = llama_vocab_n_tokens(vocab);
        if (vocabSize < 128266 + 7 * 4096) throw std::runtime_error("GGUF vocabulary is incompatible with Orpheus 3B audio codes");
        const auto text = str(env, prompt);
        std::vector<llama_token> tokens(512);
        int n = llama_tokenize(vocab, text.c_str(), text.size(), tokens.data(), tokens.size(), true, false);
        if (n < 0 || n > 500) throw std::runtime_error("Prompt too long");
        tokens.resize(n);
        tokens.insert(tokens.begin(), 128259);
        tokens.insert(tokens.end(), {128009,128260,128261,128257});
        if (llama_decode(ctx.get(), llama_batch_get_one(tokens.data(), tokens.size())) != 0)
            throw std::runtime_error("Prompt inference failed");
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_penalties(64, 1.3f, 0.0f, 0.0f));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.8f, 1));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.6f));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(42));
        std::vector<jint> output;
        const int limit = std::min<int>(maxTokens, 2048 - tokens.size() - 1);
        for (int i=0; i<limit && !cancelled.load(); ++i) {
            const int position = output.size() % 7;
            const int start = 128266 + position * 4096;
            // Constrain sampling to the expected SNAC codebook; a quantized model
            // can otherwise emit ordinary text or a code from the wrong level.
            float * logits = llama_get_logits_ith(ctx.get(), -1);
            if (!logits) throw std::runtime_error("Missing inference logits");
            const bool mayStop = position == 0 && output.size() >= 28;
            bool finite = false;
            for (int id = 0; id < vocabSize; ++id) {
                const bool audio = id >= start && id < start + 4096;
                const bool stop = mayStop && (id == 128258 || id == 128262 || id == 128009);
                if ((!audio && !stop) || !std::isfinite(logits[id])) {
                    logits[id] = -std::numeric_limits<float>::infinity();
                } else finite = true;
            }
            if (!finite) throw std::runtime_error("No finite logits in expected audio codebook");
            auto token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (mayStop && (token == 128258 || token == 128262 || token == 128009)) break;
            if (token < start || token >= start + 4096)
                throw std::runtime_error("Invalid constrained token " + std::to_string(token) + " at position " + std::to_string(position));
            output.push_back(token);
            if (output.size() % 70 == 0) {
                __android_log_print(ANDROID_LOG_INFO, "OrpheusNative", "Generated %zu audio tokens", output.size());
            }
            if (llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) != 0)
                throw std::runtime_error("Audio token inference failed");
        }
        if (cancelled.load()) throw std::runtime_error("Cancelled");
        output.resize(output.size() / 7 * 7);
        if (output.empty()) throw std::runtime_error("No complete audio frame");
        auto result = env->NewIntArray(output.size());
        if (result) env->SetIntArrayRegion(result, 0, output.size(), output.data());
        return result;
    } catch (const std::exception &e) { __android_log_print(ANDROID_LOG_ERROR, "OrpheusNative", "%s", e.what()); fail(env, e.what()); return nullptr; }
}
