#!/usr/bin/env node
// Quality harness for the GSR shader. Compiles the exact shader body shipped in the app inside
// headless Chromium (WebGL2 / GLSL ES 3.00, so it also checks the shader against a strict ES
// compiler), runs it on a procedural pixel-art scene and prints PSNR against a supersampled
// ground truth. Writes PNGs of every method to the output directory.
//
// Usage: node run.cjs [outputDir] [extraShader.frag ...]
//   extra shaders must use the Bedrock TAAU interface (see harness.js) and are scored too.

const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const repoCore = path.resolve(__dirname, '../../core/src/main/resources/gsr');
const body = fs.readFileSync(path.join(repoCore, 'sgsr_bedrock_body.glsl'), 'utf8');
const scene = fs.readFileSync(path.join(repoCore, 'preview_scene.glsl'), 'utf8');

// Declarations as they appear in the game's TAAU pass (interface only).
const PREAMBLE = `#version 300 es
precision mediump float;
precision highp int;
uniform highp sampler2D s_InputBufferMotionVectors;
uniform highp sampler2D s_InputFinalColor;
uniform highp sampler2D s_InputTAAHistory;
uniform highp vec4 DisplayResolution;
uniform highp vec4 RecipDisplayResolution;
uniform highp vec4 RenderResolution;
uniform highp vec4 ResolutionRatiosAndFPEpsilon;
uniform highp vec4 SubPixelJitterAndValidHistory;
uniform highp vec4 TAAUpscalingParameters;
in highp vec2 v_texcoord0;
layout(location = 0) out highp vec4 bgfx_FragData0;
#define GSR_UV v_texcoord0
#define GSR_OUT bgfx_FragData0
`;

const gsr = (defines) => PREAMBLE + defines.map((d) => `#define ${d}\n`).join('') + body;

async function main() {
  const outDir = path.resolve(process.argv[2] || 'harness-out');
  fs.mkdirSync(outDir, { recursive: true });
  const extra = {};
  for (const f of process.argv.slice(3)) extra[path.basename(f, path.extname(f))] = fs.readFileSync(f, 'utf8');

  const browser = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
  const page = await browser.newPage();
  page.on('console', (m) => console.log('[page]', m.text()));
  await page.setContent('<html><body></body></html>');
  await page.addScriptTag({ path: path.join(__dirname, 'harness.js') });

  const scenarios = [
    { name: 'static-50pct-1frame', scale: 0.5, frames: 1, jitter: false, pan: [0, 0] },
    { name: 'static-67pct-1frame', scale: 2 / 3, frames: 1, jitter: false, pan: [0, 0] },
    { name: 'static-50pct-32frames-jitter', scale: 0.5, frames: 32, jitter: true, pan: [0, 0] },
    { name: 'pan-50pct-32frames-jitter', scale: 0.5, frames: 32, jitter: true, pan: [1.5, 0.5] },
  ];

  const upscalers = {
    'gsr-spatial': gsr(['GSR_TEMPORAL 0']),
    'gsr-spatial-noedgedir': gsr(['GSR_TEMPORAL 0', 'GSR_USE_EDGE_DIRECTION 0']),
    'gsr-temporal': gsr([]),
    ...extra,
  };

  let failed = false;
  for (const s of scenarios) {
    const res = await page.evaluate((cfg) => window.runHarness(cfg), {
      upscalers, scene, display: [960, 640], scale: s.scale, frames: s.frames, jitter: s.jitter,
      panPxPerFrame: s.pan, taauParams: [1.0, 1.5, 1.0, 1.0],
    });
    console.log(`\n${s.name}: render ${res.render.join('x')} -> display ${res.display.join('x')}`);
    for (const [name, v] of Object.entries(res.results)) {
      console.log(`  ${name.padEnd(24)} PSNR ${v.toFixed(2)} dB`);
      if (!Number.isFinite(v) || v < 10) failed = true; // garbage output guard
    }
    for (const [name, url] of Object.entries(res.images)) {
      fs.writeFileSync(path.join(outDir, `${s.name}--${name}.png`), Buffer.from(url.split(',')[1], 'base64'));
    }
  }
  await browser.close();
  if (failed) {
    console.error('\nFAIL: a method produced garbage output');
    process.exit(1);
  }
  console.log(`\nImages written to ${outDir}`);
}

main().catch((e) => { console.error(e); process.exit(1); });
