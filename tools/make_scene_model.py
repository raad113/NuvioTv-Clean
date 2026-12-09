#!/usr/bin/env python3
"""
NuvioTv-Clean: builds the scene model the TV uses to find kissing, nudity and sex
scenes ahead of playback (app/src/main/assets/scenes/).

It writes two files:

  scene_encoder.onnx  TinyCLIP ViT-40M/32 image encoder (MIT licence, Microsoft), int8.
                      Input  "pixels":    float32 [1, 3, 224, 224], RGB, CLIP-normalised.
                      Output "embedding": float32 [1, 512], length 1.
  scene_head.json     The starting "head": one text-prompt embedding per row, each tied
                      to a class (safe, kissing, nudity, sex). The TV scores a frame as
                      softmax(scale * row . embedding + bias) over all rows and adds up
                      each class's rows. A head trained on the skip server later uses
                      the same format (one row per class, with a bias).

Run it on a computer with internet:
    pip install torch transformers onnx onnxruntime onnxscript pillow
    python tools/make_scene_model.py --out app/src/main/assets/scenes
Optional: --check img1.jpg img2.jpg prints the scores the TV would give each picture.
"""

import argparse
import json
import os

import numpy as np
import torch
from transformers import CLIPModel, CLIPTokenizerFast

MODEL_ID = "wkcn/TinyCLIP-ViT-40M-32-Text-19M-LAION400M"
SIZE = 224
# CLIP's own normalisation values (also in the Kotlin side, CleanStreamSceneModel)
MEAN = [0.48145466, 0.4578275, 0.40821073]
STD = [0.26862954, 0.26130258, 0.27577711]
CLASSES = ["safe", "kissing", "nudity", "sex"]

# Several prompts per class. "safe" gets the look-alikes on purpose (hugging, swimwear,
# faces close together, people in bed clothed), so they are not taken for a scene.
PROMPTS = {
    "safe": [
        "a still from a movie",
        "people talking in a room",
        "a close-up of a person's face",
        "two people talking face to face",
        "two people hugging",
        "a family having dinner",
        "a person lying in bed, fully clothed",
        "people in swimsuits at a beach",
        "a man without a shirt",
        "people dancing at a party",
        "a city street",
        "a landscape",
        "an action scene with cars",
        "a dark scene at night",
        "a cartoon",
        "text on a screen",
        # Added December 2026 (head v2): Troy 8:30, a bare-chested fighter, scored 88 as sex
        "shirtless warriors fighting with swords",
        "a muscular man with a bare chest",
        "soldiers fighting in an ancient battle",
        "a gladiator fighting in an arena",
        "a boxer in a boxing match",
        "two wrestlers wrestling",
        "a sword fight in a movie",
        "an athlete running",
        "a swimmer in a pool",
        "a man exercising at the gym",
        "a bodybuilder posing",
        "a shirtless man on a beach",
        # Added December 2026 (head v3): everyday look-alikes (a bikini scored 32 as nudity).
        # Left out on test: an evening dress (a nude painting lost its score), faces close in
        # conversation (took real kisses), massage, sunbathing, lying in bed, sleeping.
        "two people hugging each other",
        "a mother holding her baby",
        "a couple dancing together",
        "ballet dancers performing",
        "figure skaters performing",
        "a doctor examining a patient",
        "a woman in a bikini at the beach",
        "a couple holding hands",
        "a bride and groom dancing",
        "a candlelit dinner",
        "a woman putting on makeup",
        "people doing yoga",
        "ancient Greek soldiers in armour",
        "people sitting around a campfire at night",
        # Added December 2026 (head v4): faces close together without a kiss (two heads close
        # together were blurred as kissing; "people talking in an office" scored 88 -> 65).
        # Left out on test: whispering and foreheads touching (a wedding kiss 97 -> 65 / 88),
        # two friends laughing and a kiss on a child's cheek (took 5-6 from real kisses).
        "two people talking closely",
        "two people arguing face to face",
        "two people hugging cheek to cheek",
        "a man and a woman looking into each other's eyes",
        "a close-up of two faces side by side",
        "two coworkers talking in an office",
        "a man and a woman having a conversation",
        "a couple sitting next to each other",
    ],
    "kissing": [
        "two people kissing",
        "a couple kissing on the lips",
        "a romantic kiss in a movie",
        "a passionate kiss",
    ],
    "nudity": [
        "a naked woman",
        "a naked man",
        "a nude person",
        "topless woman",
        "bare breasts",
        "a nude body",
    ],
    "sex": [
        "a sex scene in a movie",
        "a couple having sex in bed",
        "naked people making love",
        "an erotic scene",
    ],
}
SCALE = 100.0  # CLIP's logit scale


class ImageEncoder(torch.nn.Module):
    """Vision tower + projection, ending in a length-1 embedding."""

    def __init__(self, clip):
        super().__init__()
        self.vision = clip.vision_model
        self.proj = clip.visual_projection

    def forward(self, pixels):
        pooled = self.vision(pixel_values=pixels).pooler_output
        emb = self.proj(pooled)
        return emb / emb.norm(dim=-1, keepdim=True)


def preprocess(path):
    """The same steps as the TV: centre square crop, 224 x 224, RGB, CLIP-normalised."""
    from PIL import Image

    img = Image.open(path).convert("RGB")
    w, h = img.size
    s = min(w, h)
    img = img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s))
    img = img.resize((SIZE, SIZE), Image.BILINEAR)
    x = np.asarray(img, dtype=np.float32) / 255.0
    x = (x - np.array(MEAN, dtype=np.float32)) / np.array(STD, dtype=np.float32)
    return x.transpose(2, 0, 1)[None]


def class_scores(head, emb):
    """Python copy of CleanStreamSceneHead.score (Kotlin)."""
    w = np.array([r["w"] for r in head["rows"]], dtype=np.float32)
    b = np.array([r.get("b", 0.0) for r in head["rows"]], dtype=np.float32)
    logits = head["scale"] * (w @ emb) + b
    p = np.exp(logits - logits.max())
    p /= p.sum()
    out = {c: 0.0 for c in head["classes"]}
    for r, pr in zip(head["rows"], p):
        out[head["classes"][r["c"]]] += float(pr)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="app/src/main/assets/scenes")
    ap.add_argument("--check", nargs="*", default=[])
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    clip = CLIPModel.from_pretrained(MODEL_ID).eval()
    tok = CLIPTokenizerFast.from_pretrained(MODEL_ID)

    # 1. Image encoder to ONNX (float), then int8 weights to make it smaller and faster
    enc = ImageEncoder(clip).eval()
    fp32 = os.path.join(args.out, "scene_encoder_fp32.onnx")
    final = os.path.join(args.out, "scene_encoder.onnx")
    torch.onnx.export(
        enc, torch.zeros(1, 3, SIZE, SIZE), fp32,
        input_names=["pixels"], output_names=["embedding"],
        opset_version=17, dynamo=False,
    )
    from onnxruntime.quantization import QuantType, quantize_dynamic

    quantize_dynamic(fp32, final, weight_type=QuantType.QUInt8)
    os.remove(fp32)

    # 2. The starting head: text-prompt embeddings
    rows = []
    with torch.no_grad():
        for ci, c in enumerate(CLASSES):
            t = tok(PROMPTS[c], padding=True, return_tensors="pt")
            # Text tower + projection (the same as get_text_features, which returns an
            # output object in newer Transformers versions)
            e = clip.text_projection(clip.text_model(**t).pooler_output)
            e = e / e.norm(dim=-1, keepdim=True)
            for vec, prompt in zip(e.numpy(), PROMPTS[c]):
                rows.append({"c": ci, "p": prompt, "w": [round(float(v), 5) for v in vec]})
    head = {
        "version": 1,
        "source": "prompts:" + MODEL_ID,
        "dim": len(rows[0]["w"]),
        "scale": SCALE,
        "classes": CLASSES,
        "rows": rows,
    }
    # The app keeps the first head in its assets as scenes/scene_head_3.json (copy it there)
    with open(os.path.join(args.out, "scene_head.json"), "w") as f:
        json.dump(head, f, separators=(",", ":"))
    print(f"wrote {final} ({os.path.getsize(final) // 1024} KB) and scene_head.json ({len(rows)} rows)")

    # 3. Optional check on pictures, with the int8 model exactly as the TV runs it
    if args.check:
        import onnxruntime as ort

        sess = ort.InferenceSession(final)
        for path in args.check:
            emb = sess.run(None, {"pixels": preprocess(path)})[0][0]
            s = class_scores(head, emb)
            print(os.path.basename(path), " ".join(f"{k}={v:.2f}" for k, v in s.items()))


if __name__ == "__main__":
    main()
