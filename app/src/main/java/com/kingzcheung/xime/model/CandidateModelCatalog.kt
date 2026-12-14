package com.kingzcheung.xime.model

/** Optional scoring resources; ordinary Chinese dictionaries do not depend on these downloads. */
object CandidateModelCatalog {
    const val GRAMMAR = "t9-grammar"
    const val SENTENCE = "t9-sentence"
    const val NGRAM = "t9-ngram"
    const val NGRAM_SMALL = "t9-ngram-small"
    const val NGRAM_LITE = "t9-ngram-lite"
    /** 整句模型的几档，写同一套 rime/t9_ngram.lm + t9_rerank.onnx + t9_rerank.vocab，只用一档。 */
    val NGRAM_TIERS = listOf(NGRAM, NGRAM_SMALL, NGRAM_LITE)
    private const val RELEASE = "https://github.com/Cyletix/CyIME/releases/download/models/"
    private const val SOURCE = "https://raw.githubusercontent.com/Cyletix/CyIME/6cc85b1c08a90a68eca0bd8d018fdb33e7e3d791/app/src/main/assets/rime_chinese/"
    private fun rerankVocab() = ModelFile(
        "t9_rerank.vocab",
        RELEASE + "t9_rerank-v1.vocab",
        "19dcc77a208c458ef8a17593e642fb2ab560e6f2bbbef6f3190acbcb7826da43",
        32005L,
        mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_rerank-v1.vocab"),
    )

    val models = listOf(
        // 2026-12-10 整句大升级：词组 N-gram（v10d / 音节冲突加权 Stolcke V3 v10e）+ 树注意力前缀复用 INT8 神经重排（t9_rerank.onnx）。
        // 引擎按方案的 t9/ngram_model 在 rime 用户目录找 t9_ngram.lm，停顿重排同目录热加载 t9_rerank.vocab + t9_rerank.onnx；
        // 各档首个文件保持为唯一的 t9_ngram.lm（供 activeVariant 区分当前生效档位），完整发布包默认内置 v10d-dr5pro。
        ModelInfo(NGRAM, "整句模型(完整，198 MB)", "九键、14 键、26 键、双拼通用：完整词组模型配 6 层树注意力重排（详情页另可选 8 层增强版），长句首选显著提升。", ModelCategory.CANDIDATE,
            versions = listOf(
            ModelVersion(version = "v10d-dr5pro", size = "197.6 MB", changelog = "升级 v10d 词组模型与 6 层树注意力神经重排，九键、14 键、26 键与双拼整句首选大幅提升。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-model-v10d-p1e-08.c3.lm",
                    "1e213c5513247a14eac69d4c18e1d14838caba7700840ffbf8ada6635e8ce751", 190158296L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-model-v10d-p1e-08.c3.lm")),
                rerankVocab(),
                ModelFile("t9_rerank.onnx", RELEASE + "t9_rerank-dr5-pro.onnx",
                    "2755e269e578482e6c826a7d9e2316e50782d966ed150d234e69df1418110a06", 17021836L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_rerank-dr5-pro.onnx")),
            )),
            ModelVersion(version = "v10d-r6pro", size = "213.6 MB", changelog = "完整 v10d 词组模型配 8 层树注意力神经重排，适合高配设备追求极限长句准确率。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-model-v10d-p1e-08.c3.lm",
                    "1e213c5513247a14eac69d4c18e1d14838caba7700840ffbf8ada6635e8ce751", 190158296L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-model-v10d-p1e-08.c3.lm")),
                rerankVocab(),
                ModelFile("t9_rerank.onnx", RELEASE + "t9_rerank-r6-pro.onnx",
                    "0ee576ef717815dea1e823c826df9e6fdfa3b34741c23f2174036ed7678ae6b1", 33757851L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_rerank-r6-pro.onnx")),
            )),
            ModelVersion(version = "v3-ls-tri-jue1105-c3", retired = true, size = "202.9 MB", changelog = "旧版词组模型，已被 v10d-dr5pro 取代。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v3-ls-tri-jue1105-c3.lm",
                    "8b2bc59bfeb961afb7f4e2338c64a1d19972f9be3bc8bf43afb3c164765b91bc", 212705538L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v3-ls-tri-jue1105-c3.lm")),
            )),
            ModelVersion(version = "v3-ls-tri-c3", retired = true, changelog = "被 v3-ls-tri-jue1105-c3 取代（只修了「觉的」）。", size = "202.9 MB", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v3-ls-tri-c3.lm",
                    "11cee2cbd87f42cb18ddcd2b38ac2c2ef9e4a778c64da68f8c6f615e4050c867", 212706156L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v3-ls-tri-c3.lm")),
            )),
            // 旧版 370 MB 格式：只用来认出老版本留下的文件，让它在模型管理里可见、可删、可被新版替换；不作为下载版本。
            ModelVersion(version = "v3-ls-tri", retired = true, changelog = "旧格式，可删除后改装新版。", size = "350.6 MB", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v3-ls-tri.lm",
                    "766c21385a6d3e5ad22a0367373531d0c7bed4bc31074a5265da8ad1a3d46f12", 367598664L),
            )))),
        ModelInfo(NGRAM_SMALL, "整句模型(精简，49 MB)", "不到旧精简版一半体积，配 6 层树注意力重排，准确率反超旧完整版。几档选一。WDIME 自行训练。", ModelCategory.CANDIDATE,
            versions = listOf(
            ModelVersion(version = "v10e-34m-dr5pro", size = "48.5 MB", changelog = "音节冲突加权剪枝词组模型配 6 层树注意力重排，体积减半、长句更准。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v10e-34m-v3.c3.lm",
                    "2c458d0d52ce87bdbbd02e062bf7d58b23b6c5c806d0366f51e3a7667c363397", 33753368L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v10e-34m-v3.c3.lm")),
                rerankVocab(),
                ModelFile("t9_rerank.onnx", RELEASE + "t9_rerank-dr5-pro.onnx",
                    "2755e269e578482e6c826a7d9e2316e50782d966ed150d234e69df1418110a06", 17021836L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_rerank-dr5-pro.onnx")),
            )),
            ModelVersion(version = "v4-ls-p5e-8-c3", retired = true, size = "104.6 MB", changelog = "旧精简版，已被体积更小更准的 v10e-34m-dr5pro 取代。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v4-ls-p5e-8-c3.lm",
                    "7d346a1fa2b332bdd764d1b91bc8002526cb7d563fea091f6b861279be025c4e", 109685894L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v4-ls-p5e-8-c3.lm")),
            )))),
        // 2026-12-10 小模型升级（v10e-17m-v3 + 4 层树注意力重排 rs1_dr5，合共 24.0 MiB）：
        // 在未见全布局评测（九键 / 14 键 / 26 键 / 双拼）上越级超越旧 200 MB 完整版，逐键零额外耗时。
        ModelInfo(NGRAM_LITE, "整句模型(小，24 MB)", "强烈推荐：仅 24 MB，含词组模型与 4 层树注意力重排，逐键一样快，长句比旧 200 MB 版更准。几档选一。WDIME 自行训练。", ModelCategory.CANDIDATE,
            versions = listOf(
            ModelVersion(version = "v10e-17m-rs1", size = "24.0 MB", changelog = "升级音节冲突加权词组模型与 4 层树注意力重排，全布局整句首选大幅提升。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v10e-17m-v3.c3.lm",
                    "3c83b5f4956e601a4f7f412dfe2525d0bd4753b86a98938c1b23a0f3fa51b293", 17756968L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v10e-17m-v3.c3.lm")),
                rerankVocab(),
                ModelFile("t9_rerank.onnx", RELEASE + "t9_rerank-rs1-dr5.onnx",
                    "7cd96bf53a456873062e729cfd3f914928b93bf06d3e6b896a3031b46a759bb8", 7390421L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_rerank-rs1-dr5.onnx")),
            )),
            ModelVersion(version = "v10d-s1", retired = true, size = "16.9 MB", changelog = "旧小模型，已被带树注意力重排的 v10e-17m-rs1 取代。", files = listOf(
                ModelFile("t9_ngram.lm", RELEASE + "t9_ngram-v10d-s1.lm",
                    "921a684bb6569c343ae897bde7a6e729af3e05756214aa0c4c0a35029417d87b", 17756968L,
                    mirrors = listOf(DownloadMirrors.CYIME_MODELSCOPE + "t9_ngram-v10d-s1.lm")),
            )))),
        // 九键词组模型在全部回放测试集上都比它准（t9-ngram-handover-20261010.md），体积不到它的三分之一：不再提供下载。
        // 条目保留：认出已下载的文件；没装词组模型的人它仍在起作用，装了词组模型后由 dropSupersededGrammar 删掉。
        ModelInfo(GRAMMAR, "九键语法增强(已停用)", "已停用，请改装整句模型。来源：RIME-LMDG，CC-BY-4.0。", ModelCategory.CANDIDATE,
            versions = listOf(ModelVersion(version = "lts-e34500ab", retired = true, size = "398.7 MB", files = listOf(
                // 上游 2026-10-30 前又替换了 LTS 资产（仍是 Rime::Grammar/1.0 格式，418,078,764 字节），资产 650124920 那份已下不到。
                // 先走上游固定文件名，上游再换文件时哈希对不上，就改用 CyIME Release 里转存的这一份。
                ModelFile("wanxiang-lts-zh-hans.gram", "https://github.com/amzxyz/RIME-LMDG/releases/download/LTS/wanxiang-lts-zh-hans.gram",
                    "e34500ab44626dc039a0641792ecba98ab63307646eb3d29186be56608ffe094", 418078764L,
                    mirrors = listOf(RELEASE + "wanxiang-lts-zh-hans-e34500ab.gram")),
            )),
            ModelVersion(version = "lts-650124920", retired = true, size = "380.0 MB", files = listOf(
                // 上游 2026-10-17 替换了 LTS 资产（同为 Rime::Grammar/1.0 格式），旧资产 602588267 已 404。
                ModelFile("wanxiang-lts-zh-hans.gram", "https://api.github.com/repos/amzxyz/RIME-LMDG/releases/assets/650124920",
                    "1849e5e4acbdbfaf41fceeb86b739d5d0c85d574bd8a688562cba1e6beb78488", 398505004L),
            )),
            // 旧版：上游已下架，只用来认出设备上已有的文件并允许删除。
            ModelVersion(version = "lts-602588267", retired = true, size = "390.4 MB", files = listOf(
                ModelFile("wanxiang-lts-zh-hans.gram", "https://api.github.com/repos/amzxyz/RIME-LMDG/releases/assets/602588267",
                    "873cbbb359fcf4df8b200183683ddc8be7b321eac4c864f8d2c7fc3136d4279f", 409412652L),
            )))),
        // 九键方案已不再加载这个模型；条目保留，让已下载的用户能在模型管理里删除它。
        ModelInfo(SENTENCE, "九键长句增强(已停用)", "已停用，可删除。来源：UER-py，Apache-2.0。", ModelCategory.CANDIDATE,
            versions = listOf(ModelVersion(version = "uer-int8-v1", retired = true, size = "33.8 MB", files = listOf(
                ModelFile("t9_sentence.vocab", SOURCE + "t9_sentence.vocab",
                    "45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c", 109540L),
                ModelFile("t9_sentence.onnx", SOURCE + "t9_sentence.onnx",
                    "159576a96e282f929f5726d53bae5322dc41235d3deef40e806297d9e69ca4fc", 35300003L),
            )))),
    )
}
