#!/usr/bin/env python3
"""Genera los avisos de voz (OGG Vorbis mono) con Piper es_MX-claude-high mediante sherpa-onnx.
Uso: generar_voz.py <carpeta del modelo> <carpeta de salida>"""
import subprocess, sys, os
import numpy as np, sherpa_onnx, soundfile as sf

FRASES = {
    "en_2km": "En dos kilómetros,", "en_1km": "En un kilómetro,",
    "en_500": "En quinientos metros,", "en_200": "En doscientos metros,",
    "der": "gira a la derecha.", "izq": "gira a la izquierda.",
    "lig_der": "gira ligeramente a la derecha.", "lig_izq": "gira ligeramente a la izquierda.",
    "cer_der": "da vuelta cerrada a la derecha.", "cer_izq": "da vuelta cerrada a la izquierda.",
    "u": "da vuelta en u.", "incorp": "incorpórate al carril.", "rampa": "toma la rampa.",
    "salida": "toma la salida.", "salida_der": "toma la salida a la derecha.", "salida_izq": "toma la salida a la izquierda.",
    "mant_der": "mantente a la derecha.", "mant_izq": "mantente a la izquierda.",
    "glor": "entra a la glorieta.",
    "glor1": "en la glorieta, toma la primera salida.", "glor2": "en la glorieta, toma la segunda salida.",
    "glor3": "en la glorieta, toma la tercera salida.", "glor4": "en la glorieta, toma la cuarta salida.",
    "glor5": "en la glorieta, toma la quinta salida.",
    "destino": "llegarás a tu destino.", "llegada": "Has llegado a tu destino.",
    "inicio": "Iniciando la navegación.", "recalc": "Recalculando la ruta.",
    "sin_gps": "Se perdió la señal del GPS.",
}
d, out = sys.argv[1].rstrip('/') + '/', sys.argv[2]
os.makedirs(out, exist_ok=True)
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
    vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=d + 'es_MX-claude-high.onnx', tokens=d + 'tokens.txt', data_dir=d + 'espeak-ng-data'),
    num_threads=2)))
for k, t in FRASES.items():
    a = tts.generate(t, sid=0, speed=1.0)
    x = np.asarray(a.samples, dtype=np.float32)
    idx = np.where(np.abs(x) > 0.01)[0]                      # recorta silencios
    pad = int(a.sample_rate * (0.05 if k.startswith('en_') else 0.08))
    x = x[max(0, idx[0] - pad): idx[-1] + pad]
    x = x / max(1e-6, np.abs(x).max()) * 0.92                # mismo volumen en todos
    sf.write('/tmp/_v.wav', x, a.sample_rate)
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', '/tmp/_v.wav', '-ac', '1', '-ar', '22050',
                    '-c:a', 'libvorbis', '-q:a', '2', '-map_metadata', '-1', f'{out}/{k}.ogg'], check=True)
    print(f'{k:11s} {len(x) / a.sample_rate:4.1f} s  {os.path.getsize(f"{out}/{k}.ogg"):6d} B  {t}')
