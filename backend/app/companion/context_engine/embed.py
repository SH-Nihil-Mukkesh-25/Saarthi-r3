# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Local embedder for the context engine, loaded once per process. No network on the read path.

CONTEXT_EMBEDDER=e5 (default): Xenova/multilingual-e5-small int8 ONNX, used only when onnxruntime,
tokenizers and the weights are already cached (CONTEXT_HF_CACHE, never committed to git). Set
CONTEXT_EMBEDDER_DOWNLOAD=1 to allow a one-time download. When any of that is missing, the engine
falls back to Saarthi's hashing embedder (app/integrations/embedder.py) and logs it once.
"""
from __future__ import annotations

import os
from functools import cache, lru_cache
from pathlib import Path

import numpy as np

from app.core.logging import get_logger

log = get_logger(__name__)

HF = Path(os.environ.get("CONTEXT_HF_CACHE", Path(__file__).resolve().parents[3] / "data/hf"))
HASH_DIM = 384

MODELS = {
    # name: (repo, onnx file, extra files, pooling, query prefix, doc prefix)
    "e5": ("Xenova/multilingual-e5-small", "onnx/model_quantized.onnx", [], "mean", "query: ", "passage: "),
}


def _fetch(repo: str, name: str) -> str:
    from huggingface_hub import hf_hub_download

    try:
        return hf_hub_download(repo, name, cache_dir=HF, local_files_only=True)
    except Exception:
        if os.environ.get("CONTEXT_EMBEDDER_DOWNLOAD") != "1":
            raise
        return hf_hub_download(repo, name, cache_dir=HF)


class Embedder:
    def __init__(self, name: str):
        import onnxruntime as ort
        from tokenizers import Tokenizer

        repo, onnx, extra, self.pool, self.qp, self.dp = MODELS[name]
        self.name = name
        for f in extra:
            _fetch(repo, f)
        o = ort.SessionOptions()
        o.intra_op_num_threads = int(os.environ.get("CONTEXT_ORT_THREADS", "4"))
        self.sess = ort.InferenceSession(_fetch(repo, onnx), o, providers=["CPUExecutionProvider"])
        self.inputs = {i.name for i in self.sess.get_inputs()}
        self.tok = Tokenizer.from_file(_fetch(repo, "tokenizer.json"))
        self.tok.enable_truncation(256)
        self.tok.enable_padding()
        self.dim = self._enc(["warm up"], "").shape[1]

    def _enc(self, texts: list[str], prefix: str) -> np.ndarray:
        enc = self.tok.encode_batch([prefix + t for t in texts])
        ids = np.array([e.ids for e in enc], dtype=np.int64)
        mask = np.array([e.attention_mask for e in enc], dtype=np.int64)
        feed = {"input_ids": ids, "attention_mask": mask}
        if "token_type_ids" in self.inputs:
            feed["token_type_ids"] = np.zeros_like(ids)
        out = self.sess.run(None, feed)
        v = out[1] if self.pool == "sent" else (out[0] * mask[..., None]).sum(1) / mask.sum(1, keepdims=True)
        v = v.astype(np.float32)
        return v / np.linalg.norm(v, axis=1, keepdims=True)

    @lru_cache(maxsize=512)  # noqa: B019  one Embedder per process (embedder() is cached)
    def query(self, text: str) -> np.ndarray:
        return self._enc([text], self.qp)[0]

    def docs(self, texts: list[str], batch: int = 32) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dim), np.float32)
        return np.vstack([self._enc(texts[i : i + batch], self.dp) for i in range(0, len(texts), batch)])


class HashEmbedder:
    """Saarthi's LocalHashEmbedder behind Maga's query/docs interface (lexical, not semantic)."""

    name = "hash"

    def __init__(self, dim: int = HASH_DIM):
        from app.integrations.embedder import LocalHashEmbedder

        self._h = LocalHashEmbedder(dimension=dim)
        self.dim = dim

    def _one(self, text: str) -> np.ndarray:
        v = self._h._encode_one(text)
        return np.asarray(v, np.float32) if v is not None else np.zeros(self.dim, np.float32)

    @lru_cache(maxsize=512)  # noqa: B019
    def query(self, text: str) -> np.ndarray:
        return self._one(text)

    def docs(self, texts: list[str], batch: int = 32) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dim), np.float32)
        return np.vstack([self._one(t) for t in texts])


@cache
def embedder(name: str | None = None) -> Embedder | HashEmbedder:
    name = name or os.environ.get("CONTEXT_EMBEDDER", "e5")
    if name == "hash":
        return HashEmbedder()
    try:
        return Embedder(name)
    except Exception as e:  # missing package or weights: lexical fallback, logged once
        log.warning("context_embedder_fallback", wanted=name, reason=type(e).__name__)
        return HashEmbedder()
