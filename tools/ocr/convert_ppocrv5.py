"""Developer-machine-only PP-OCRv5 model download, conversion (ONNX + NCNN), and manifest generator.

Never shipped in the APK or backend runtime.
Pinned official toolchain versions (verified compatible with PaddlePaddle 3.0 / PP-OCRv5):
  - paddlepaddle==3.0.0
  - paddleocr==3.0.0
  - paddle2onnx>=2.0.0
  - pnnx>=20250501
  - ncnn==20261020
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import subprocess
import tarfile
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Literal

TOOL_VERSIONS: dict[str, str] = {
    "paddlepaddle": "3.0.0",
    "paddleocr": "3.0.0",
    "paddle2onnx": ">=2.0.0",
    "pnnx": ">=20250501",
    "ncnn": "20261020",
}

ModelKind = Literal["det", "rec", "dict"]
ModelScript = Literal["shared", "latin", "tamil", "devanagari"]


@dataclass(frozen=True)
class OfficialModelSpec:
    model_id: str
    script: ModelScript
    kind: Literal["det", "rec"]
    version: str
    tar_url: str
    dict_url: str | None
    licence: str = "Apache-2.0"
    source: str = "PaddlePaddle/PaddleOCR (official paddle3.0.0 inference archive)"


OFFICIAL_MODELS: tuple[OfficialModelSpec, ...] = (
    OfficialModelSpec(
        model_id="PP-OCRv5_mobile_det",
        script="shared",
        kind="det",
        version="paddle3.0.0-v5",
        tar_url=(
            "https://paddle-model-ecology.bj.bcebos.com/paddlex/"
            "official_inference_model/paddle3.0.0/PP-OCRv5_mobile_det_infer.tar"
        ),
        dict_url=None,
    ),
    OfficialModelSpec(
        model_id="en_PP-OCRv5_mobile_rec",
        script="latin",
        kind="rec",
        version="paddle3.0.0-v5",
        tar_url=(
            "https://paddle-model-ecology.bj.bcebos.com/paddlex/"
            "official_inference_model/paddle3.0.0/en_PP-OCRv5_mobile_rec_infer.tar"
        ),
        dict_url=(
            "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/"
            "ppocr/utils/dict/ppocrv5_en_dict.txt"
        ),
    ),
    OfficialModelSpec(
        model_id="ta_PP-OCRv5_mobile_rec",
        script="tamil",
        kind="rec",
        version="paddle3.0.0-v5",
        tar_url=(
            "https://paddle-model-ecology.bj.bcebos.com/paddlex/"
            "official_inference_model/paddle3.0.0/ta_PP-OCRv5_mobile_rec_infer.tar"
        ),
        dict_url=(
            "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/"
            "ppocr/utils/dict/ppocrv5_ta_dict.txt"
        ),
    ),
    OfficialModelSpec(
        model_id="devanagari_PP-OCRv5_mobile_rec",
        script="devanagari",
        kind="rec",
        version="paddle3.0.0-v5",
        tar_url=(
            "https://paddle-model-ecology.bj.bcebos.com/paddlex/"
            "official_inference_model/paddle3.0.0/devanagari_PP-OCRv5_mobile_rec_infer.tar"
        ),
        dict_url=(
            "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/"
            "ppocr/utils/dict/ppocrv5_devanagari_dict.txt"
        ),
    ),
)

_FORBIDDEN_BASE_HOSTS = {"localhost-personal", "example-personal"}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(65_536):
            h.update(chunk)
    return h.hexdigest()


def validate_base_url(base_url: str, *, allow_localhost_http: bool = False) -> str:
    clean = base_url.strip().rstrip("/")
    if not clean:
        return ""
    parsed = urllib.parse.urlparse(clean)
    if parsed.query or parsed.fragment:
        raise ValueError("ocrModelBaseUrl must not contain query parameters or fragments")
    host = (parsed.hostname or "").lower()
    if host in _FORBIDDEN_BASE_HOSTS:
        raise ValueError(f"Refusing placeholder host in ocrModelBaseUrl: {host}")
    if parsed.scheme == "https":
        if not host:
            raise ValueError("ocrModelBaseUrl must include a hostname")
        return clean
    if parsed.scheme == "http" and allow_localhost_http and host in {"127.0.0.1", "localhost"}:
        return clean
    raise ValueError("ocrModelBaseUrl must use HTTPS (or loopback HTTP only in local tests)")


def download_file(url: str, dest: Path, *, overwrite: bool = False) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists() and not overwrite:
        return dest
    tmp = dest.with_suffix(dest.suffix + ".tmp")
    req = urllib.request.Request(url, headers={"User-Agent": "saarthi-ocr-converter/1.0"})
    with urllib.request.urlopen(req, timeout=60) as resp, tmp.open("wb") as out:
        shutil.copyfileobj(resp, out)
    tmp.replace(dest)
    return dest


def extract_tar_safe(tar_path: Path, dest_dir: Path) -> Path:
    dest_dir.mkdir(parents=True, exist_ok=True)
    root_resolved = dest_dir.resolve()
    with tarfile.open(tar_path, "r:*") as tf:
        for member in tf.getmembers():
            target = (dest_dir / member.name).resolve()
            if not str(target).startswith(str(root_resolved)):
                raise ValueError(f"Refusing path traversal in archive: {member.name}")
        tf.extractall(dest_dir)
    return dest_dir


def find_paddle_model_dir(extracted_root: Path) -> Path:
    if (extracted_root / "inference.pdiparams").is_file():
        return extracted_root
    for child in sorted(extracted_root.iterdir()):
        if child.is_dir() and (child / "inference.pdiparams").is_file():
            return child
    raise FileNotFoundError(f"No inference.pdiparams found under {extracted_root}")


def extract_dictionary_from_inference_yml(yml_path: Path, out_dict_path: Path) -> Path:
    """Extract `PostProcess.character_dict` entries from PaddleX `inference.yml`.

    Writes UTF-8 one token per line without modifying the original `inference.yml`.
    """
    lines = yml_path.read_text(encoding="utf-8").splitlines()
    tokens: list[str] = []
    in_post = False
    in_dict = False
    dict_indent = -1

    for raw in lines:
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        if stripped.startswith("PostProcess:"):
            in_post = True
            in_dict = False
            continue
        if in_post and indent == 0 and not stripped.startswith("-"):
            break
        if in_post and stripped.startswith("character_dict:"):
            in_dict = True
            dict_indent = indent
            inline = stripped.split(":", 1)[1].strip()
            if inline.startswith("[") and inline.endswith("]"):
                parsed = json.loads(inline.replace("'", '"'))
                tokens.extend(str(x) for x in parsed)
                break
            continue
        if in_dict:
            if indent <= dict_indent and not stripped.startswith("-"):
                break
            if stripped.startswith("- "):
                val = stripped[2:].strip()
                if (val.startswith("'") and val.endswith("'")) or (
                    val.startswith('"') and val.endswith('"')
                ):
                    val = val[1:-1]
                tokens.append(val)

    if not tokens:
        raise ValueError(f"No PostProcess.character_dict found in {yml_path}")
    out_dict_path.parent.mkdir(parents=True, exist_ok=True)
    out_dict_path.write_text("\n".join(tokens) + "\n", encoding="utf-8")
    return out_dict_path


def paddle_to_onnx_command(model_dir: Path, onnx_out: Path) -> list[str]:
    has_json = (model_dir / "inference.json").is_file()
    model_file = "inference.json" if has_json else "inference.pdmodel"
    return [
        "paddle2onnx",
        "--model_dir",
        str(model_dir),
        "--model_filename",
        model_file,
        "--params_filename",
        "inference.pdiparams",
        "--save_file",
        str(onnx_out),
        "--opset_version",
        "14",
        "--enable_onnx_checker",
        "True",
    ]


def pnnx_command(
    onnx_path: Path,
    kind: Literal["det", "rec"],
    out_param: Path,
    out_bin: Path,
    *,
    fp16: bool,
) -> list[str]:
    if kind == "det":
        shapes = ["inputshape=[1,3,320,320]", "inputshape2=[1,3,256,256]"]
    else:
        shapes = ["inputshape=[1,3,48,160]", "inputshape2=[1,3,48,256]"]
    return [
        "pnnx",
        str(onnx_path),
        *shapes,
        f"fp16={1 if fp16 else 0}",
        f"ncnnparam={out_param}",
        f"ncnnbin={out_bin}",
    ]


def export_onnx(spec: OfficialModelSpec, model_dir: Path, onnx_dir: Path, *, dry_run: bool) -> Path:
    onnx_dir.mkdir(parents=True, exist_ok=True)
    onnx_out = onnx_dir / f"{spec.model_id}.onnx"
    cmd = paddle_to_onnx_command(model_dir, onnx_out)
    if not dry_run:
        subprocess.run(cmd, check=True)
    return onnx_out


def convert_to_ncnn(
    spec: OfficialModelSpec,
    onnx_path: Path,
    variant_dir: Path,
    *,
    variant: Literal["fp32", "fp16", "int8"],
    fp32_dir: Path | None = None,
    calib_table: Path | None = None,
    dry_run: bool = False,
) -> tuple[Path, Path]:
    variant_dir.mkdir(parents=True, exist_ok=True)
    param_out = variant_dir / f"{spec.model_id}.ncnn.param"
    bin_out = variant_dir / f"{spec.model_id}.ncnn.bin"
    if variant in ("fp32", "fp16"):
        cmd = pnnx_command(onnx_path, spec.kind, param_out, bin_out, fp16=(variant == "fp16"))
        if not dry_run:
            subprocess.run(cmd, check=True)
        return param_out, bin_out

    # INT8 uses ncnn2int8 against the non-overwritten FP32 model and calibration table.
    src_dir = fp32_dir or variant_dir.parent / "ncnn_fp32"
    src_param = src_dir / f"{spec.model_id}.ncnn.param"
    src_bin = src_dir / f"{spec.model_id}.ncnn.bin"
    if calib_table is None:
        raise ValueError("calib_table is required for INT8 NCNN conversion")
    cmd = [
        "ncnn2int8",
        str(src_param),
        str(src_bin),
        str(param_out),
        str(bin_out),
        str(calib_table),
    ]
    if not dry_run:
        subprocess.run(cmd, check=True)
    return param_out, bin_out


def cer(reference: str, hypothesis: str) -> float:
    ref = list(reference)
    hyp = list(hypothesis)
    if not ref:
        return 0.0 if not hyp else 1.0
    prev = list(range(len(hyp) + 1))
    for i, rc in enumerate(ref, start=1):
        curr = [i]
        for j, hc in enumerate(hyp, start=1):
            cost = 0 if rc == hc else 1
            curr.append(min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost))
        prev = curr
    return prev[-1] / float(len(ref))


def check_onnx_ncnn_parity(
    references: list[str],
    onnx_preds: list[str],
    ncnn_preds: list[str],
    *,
    max_cer_delta: float = 0.01,
) -> tuple[bool, float, float, float]:
    """Compare ONNX vs NCNN CER on the same reference strings.

    Returns (passed, onnx_cer, ncnn_cer, abs_delta).
    """
    if not (len(references) == len(onnx_preds) == len(ncnn_preds)) or not references:
        raise ValueError(
            "references, onnx_preds, and ncnn_preds must be non-empty and equal length"
        )
    onnx_cer = sum(cer(r, o) for r, o in zip(references, onnx_preds, strict=True)) / len(references)
    ncnn_cer = sum(cer(r, n) for r, n in zip(references, ncnn_preds, strict=True)) / len(references)
    delta = abs(ncnn_cer - onnx_cer)
    return (delta <= max_cer_delta, onnx_cer, ncnn_cer, delta)


VARIANT_ORDER: tuple[str, ...] = ("fp32", "fp16", "int8")
MAX_VARIANT_CER_DELTA = 0.01


def variant_bytes(specs: tuple[OfficialModelSpec, ...], work_dir: Path, variant: str) -> int | None:
    """Total det+rec weight bytes of one converted variant, or None when any file is missing."""
    total = 0
    vdir = work_dir / f"ncnn_{variant}"
    for spec in specs:
        for suffix in ("param", "bin"):
            f = vdir / f"{spec.model_id}.ncnn.{suffix}"
            if not f.is_file():
                return None
            total += f.stat().st_size
    return total


def select_shipped_variant(
    sizes: dict[str, int],
    cer_by_variant: dict[str, float] | None,
    *,
    max_cer_delta: float = MAX_VARIANT_CER_DELTA,
) -> tuple[str, str]:
    """P3 rule: ship the smallest variant whose CER is within 1.0 pp of FP32 on the reviewed set.

    Without accuracy evidence, ship FP16 (INT8 is never adopted without evidence).
    Returns (variant, reason).
    """
    available = [v for v in VARIANT_ORDER if v in sizes]
    if not available:
        raise ValueError("no converted variant available")
    if not cer_by_variant or "fp32" not in cer_by_variant:
        if "fp16" in available:
            return "fp16", (
                "no reviewed CER evidence: FP16 shipped; INT8 not adopted: no accuracy evidence"
            )
        return available[0], (
            "no reviewed CER evidence and no FP16 build: first available variant shipped"
        )
    base = cer_by_variant["fp32"]
    eligible = [
        v for v in available if v in cer_by_variant and cer_by_variant[v] - base <= max_cer_delta
    ]
    if not eligible:
        return "fp32", "no variant within the CER margin of FP32: FP32 shipped"
    best = min(eligible, key=lambda v: (sizes[v], VARIANT_ORDER.index(v)))
    return best, (
        f"smallest variant within {max_cer_delta * 100:.1f} pp CER of FP32 "
        f"(fp32={base:.4f}, {best}={cer_by_variant[best]:.4f})"
    )


def build_manifest(
    artifacts: list[dict[str, Any]],
    *,
    base_url: str,
    allow_localhost_http: bool = False,
) -> dict[str, Any]:
    clean_base = validate_base_url(base_url, allow_localhost_http=allow_localhost_http)
    files_out: list[dict[str, Any]] = []
    for item in artifacts:
        path = Path(item["path"])
        rel_name = str(item.get("rel_name") or path.name)
        url = f"{clean_base}/{rel_name}" if clean_base else ""
        files_out.append(
            {
                "id": str(item["id"]),
                "script": str(item["script"]),
                "kind": str(item["kind"]),
                "version": str(item["version"]),
                "url": url,
                "sha256": sha256_file(path),
                "bytes": path.stat().st_size,
                "licence": str(item["licence"]),
                "source": str(item["source"]),
            }
        )
    return {
        "schema_version": 1,
        "runtime": "ncnn",
        "toolchain_versions": TOOL_VERSIONS,
        "files": files_out,
    }


def collect_variant_artifacts(
    specs: tuple[OfficialModelSpec, ...],
    variant_dir: Path,
    dict_dir: Path,
    *,
    variant_tag: str,
) -> list[dict[str, Any]]:
    artifacts: list[dict[str, Any]] = []
    for spec in specs:
        param_p = variant_dir / f"{spec.model_id}.ncnn.param"
        bin_p = variant_dir / f"{spec.model_id}.ncnn.bin"
        for suffix, file_p in (("param", param_p), ("bin", bin_p)):
            if file_p.is_file():
                artifacts.append(
                    {
                        "id": f"{spec.model_id}.{suffix}",
                        "script": spec.script,
                        "kind": spec.kind,
                        "version": f"{spec.version}-{variant_tag}",
                        "path": file_p,
                        "rel_name": f"{variant_tag}/{file_p.name}",
                        "licence": spec.licence,
                        "source": spec.source,
                    }
                )
        if spec.kind == "rec":
            dict_p = dict_dir / f"{spec.model_id}.dict.txt"
            if dict_p.is_file():
                artifacts.append(
                    {
                        "id": f"{spec.model_id}.dict",
                        "script": spec.script,
                        "kind": "dict",
                        "version": f"{spec.version}-{variant_tag}",
                        "path": dict_p,
                        "rel_name": f"dicts/{dict_p.name}",
                        "licence": spec.licence,
                        "source": spec.dict_url or spec.source,
                    }
                )
    return artifacts


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Download, convert, and manifest PP-OCRv5 mobile models for Saarthi."
    )
    parser.add_argument("--work-dir", type=Path, required=True)
    parser.add_argument("--model-base-url", default="")
    parser.add_argument(
        "--variants", nargs="+", default=["fp32", "fp16"], choices=["fp32", "fp16", "int8"]
    )
    parser.add_argument(
        "--cer-report",
        type=Path,
        default=None,
        help="JSON {variant: mean CER} measured on the reviewed eval set (P3 selection evidence).",
    )
    parser.add_argument("--calib-table", type=Path, default=None)
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--allow-localhost-http", action="store_true")
    args = parser.parse_args(argv)

    raw_dir = args.work_dir / "raw"
    onnx_dir = args.work_dir / "onnx"
    dict_dir = args.work_dir / "dicts"

    if not args.dry_run:
        for spec in OFFICIAL_MODELS:
            tar_dest = raw_dir / f"{spec.model_id}_infer.tar"
            download_file(spec.tar_url, tar_dest)
            extracted = extract_tar_safe(tar_dest, raw_dir / spec.model_id)
            model_dir = find_paddle_model_dir(extracted)
            yml = model_dir / "inference.yml"
            if spec.kind == "rec":
                if yml.is_file():
                    extract_dictionary_from_inference_yml(
                        yml, dict_dir / f"{spec.model_id}.dict.txt"
                    )
                elif spec.dict_url:
                    download_file(spec.dict_url, dict_dir / f"{spec.model_id}.dict.txt")
            onnx_path = export_onnx(spec, model_dir, onnx_dir, dry_run=False)
            for v in args.variants:
                convert_to_ncnn(
                    spec,
                    onnx_path,
                    args.work_dir / f"ncnn_{v}",
                    variant=v,
                    fp32_dir=args.work_dir / "ncnn_fp32",
                    calib_table=args.calib_table,
                    dry_run=False,
                )
    else:
        for spec in OFFICIAL_MODELS:
            model_dir = raw_dir / spec.model_id
            onnx_path = export_onnx(spec, model_dir, onnx_dir, dry_run=True)
            print(" ".join(paddle_to_onnx_command(model_dir, onnx_path)))
            for v in args.variants:
                if v in ("fp32", "fp16"):
                    vdir = args.work_dir / f"ncnn_{v}"
                    print(
                        " ".join(
                            pnnx_command(
                                onnx_path,
                                spec.kind,
                                vdir / f"{spec.model_id}.ncnn.param",
                                vdir / f"{spec.model_id}.ncnn.bin",
                                fp16=(v == "fp16"),
                            )
                        )
                    )

    sizes = {
        v: b
        for v in args.variants
        if (b := variant_bytes(OFFICIAL_MODELS, args.work_dir, v)) is not None
    }
    cer_by_variant: dict[str, float] | None = None
    if args.cer_report is not None:
        raw = json.loads(args.cer_report.read_text(encoding="utf-8"))
        cer_by_variant = {str(k): float(v) for k, v in raw.items()}
    if sizes:
        primary_variant, reason = select_shipped_variant(sizes, cer_by_variant)
    else:
        primary_variant = "fp16" if "fp16" in args.variants else args.variants[0]
        reason = "dry run: no converted files to measure"
    report = {
        "sizes_bytes": sizes,
        "cer": cer_by_variant,
        "shipped": primary_variant,
        "reason": reason,
    }
    report_path = args.work_dir / "variant_report.json"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    artifacts = collect_variant_artifacts(
        OFFICIAL_MODELS,
        args.work_dir / f"ncnn_{primary_variant}",
        dict_dir,
        variant_tag=primary_variant,
    )
    manifest = build_manifest(
        artifacts,
        base_url=args.model_base_url,
        allow_localhost_http=args.allow_localhost_http,
    )
    manifest_path = args.work_dir / "ocr_models.manifest.json"
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
