# Hugging Face capabilities researched for JARVIS

Research notes for the Android 11 / 3 GB RAM target. These are candidates, not integrations. Large models and hosted Spaces should run remotely; only compact quantized or ONNX models should be considered for on-device use after benchmarking. Hugging Face Spaces may sleep, queue requests, or require a paid hardware tier; do not assume unlimited free inference.

## 20 useful capabilities

1. **Offline speech transcription** — [LiteRT Whisper Tiny INT8](https://huggingface.co/litert-community/whisper-tiny). Candidate for post-wake transcription; keep Vosk for wake-word detection until Android API 30 compatibility and speed are proven.
2. **Voice activity detection** — [Silero VAD ONNX](https://huggingface.co/onnx-community/silero-vad). Detect speech start/end and reduce silence processing.
3. **Text-to-speech** — [ResembleAI Chatterbox Space](https://huggingface.co/spaces/ResembleAI/Chatterbox). Hosted voice generation; not a replacement for Android TTS when offline.
4. **Object detection** — [Ultralytics YOLO26](https://huggingface.co/Ultralytics/YOLO26). Detect common objects from a user-opened camera screen. Check AGPL-3.0 obligations before commercial distribution.
5. **Object segmentation** — [SAM3 Demo Space](https://huggingface.co/spaces/prithivMLmods/SAM3-Demo). Separate objects from the background in an image.
6. **Printed-text OCR** — [GOT-OCR 2.0](https://huggingface.co/stepfun-ai/GOT-OCR-2.0-hf). Read text, tables, and charts from images/documents.
7. **OCR Space** — [DeepSeek OCR experimental Space](https://huggingface.co/spaces/mcp-tools/DeepSeek-OCR-experimental). Hosted OCR for screenshots and scans; experimental availability.
8. **Image captioning** — [Florence-2 Large](https://huggingface.co/florence-community/Florence-2-large). Turn a photo into a short textual description.
9. **Visual question answering** — [InternVL3-1B](https://huggingface.co/OpenGVLab/InternVL3-1B-hf). Ask questions about a selected image; likely too heavy for continuous local use on this phone.
10. **Multimodal image understanding** — [H2OVL Mississippi 2B](https://huggingface.co/h2oai/h2ovl-mississippi-2b). OCR, captioning, and visual QA; use remotely unless a smaller runtime is validated.
11. **Background removal model** — [BiRefNet](https://huggingface.co/ZhengPeng7/BiRefNet). Produce subject masks and remove image backgrounds.
12. **Background removal Space** — [not-lain/background-removal](https://huggingface.co/spaces/not-lain/background-removal). Hosted one-image background removal.
13. **Image generation** — [FLUX.1 Schnell Space](https://huggingface.co/spaces/evalstate/flux1_schnell). Generate illustrations and UI assets remotely.
14. **Image generation with text rendering** — [Qwen Image Space](https://huggingface.co/spaces/mcp-tools/Qwen-Image). Create visual assets with stronger text placement.
15. **Image editing** — [FLUX.1 Kontext Dev Space](https://huggingface.co/spaces/mcp-tools/FLUX.1-Kontext-Dev). Edit a supplied image from natural-language instructions.
16. **Photo restoration** — [InstantIR Space](https://huggingface.co/spaces/fffiloni/InstantIR). Restore degraded or low-quality photos.
17. **Photo enhancement/upscaling** — [Photo-Mate i2i Space](https://huggingface.co/spaces/prithivMLmods/Photo-Mate-i2i). Image enhancement and editing workflows.
18. **Depth estimation** — [Depth Anything V2 Small](https://huggingface.co/depth-anything/Depth-Anything-V2-Small). Estimate relative depth from a photo for scene understanding.
19. **Multilingual translation** — [NLLB-200 distilled 600M](https://huggingface.co/facebook/nllb-200-distilled-600M). Translation candidate; benchmark Portuguese and target language pairs before integration.
20. **Multilingual semantic search** — [paraphrase-multilingual-MiniLM-L12-v2](https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2). Search JARVIS notes and command help by meaning rather than exact words.

## Integration priorities

- **First, local and lightweight:** Whisper Tiny INT8 (after API 30 validation), Silero VAD, existing Android TTS, and the current ML Kit vision path.
- **Second, remote/on-demand:** OCR, Florence captioning, translation, image editing/generation, and large multimodal models. Call only after the user asks; do not keep them running in the background.
- **Do not install all 20 on the phone.** They would exceed the practical memory/storage budget and several need GPU/server inference.
- **Privacy:** camera images should remain on-device unless the user explicitly chooses a remote vision action. Do not upload camera frames continuously.
- **Commercial use:** verify each model/Space license and service terms before shipping. Hosted Spaces are demos/services, not guaranteed permanent APIs.
