// Runs inside a headless Chromium page (WebGL2). Renders a procedural, Minecraft-like pixel-art
// scene at a low "render" resolution, upscales it with several methods, and scores each result
// against a 4x4 supersampled ground truth at display resolution.
//
// window.runHarness(config) -> { results: [...], images: { name: dataURL } }
//
// config = {
//   upscalers: { name: fragmentShaderSource },   // shaders using the Bedrock TAAU interface
//   display: [W, H], scale: 0.5, frames: 32, panPxPerFrame: [x, y], taauParams: [x, y, z, w]
// }

(function () {
  const VS = `#version 300 es
in vec2 a_pos;
out highp vec2 v_texcoord0;
void main() {
  v_texcoord0 = a_pos * 0.5 + 0.5;
  gl_Position = vec4(a_pos, 0.0, 1.0);
}`;

  // Procedural scene (core/src/main/resources/gsr/preview_scene.glsl), injected by run.cjs.
  let SCENE = '';

  function sceneShaders() {
  // Aliased low-res render: one sample per render pixel at the jittered position.
  const RENDER_FS = `#version 300 es
precision highp float;
${SCENE}
uniform highp vec2 u_jitter;   // render px, Bedrock convention (x, y) -> sample at +x, -y
uniform highp float u_ratio;   // render / display
out vec4 o;
void main() {
  highp vec2 rp = gl_FragCoord.xy + vec2(u_jitter.x, -u_jitter.y);
  o = vec4(scene(rp / u_ratio), 1.0);
}`;

  // Ground truth: 4x4 supersampled at display resolution.
  const TRUTH_FS = `#version 300 es
precision highp float;
${SCENE}
out vec4 o;
void main() {
  vec3 acc = vec3(0.0);
  for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++)
    acc += scene(floor(gl_FragCoord.xy) + (vec2(x, y) + 0.5) / 4.0);
  o = vec4(acc / 16.0, 1.0);
}`;

  return { RENDER_FS, TRUTH_FS };
  }

  const MOTION_FS = `#version 300 es
precision highp float;
uniform highp vec2 u_motion;
out vec4 o;
void main() { o = vec4(0.0, 0.0, u_motion); }`;

  // Reference bilinear upscale (what Bedrock's "Bilinear" upscaling mode does).
  const BILINEAR_FS = `#version 300 es
precision highp float;
uniform highp sampler2D s_InputFinalColor;
uniform highp vec4 RenderResolution;
uniform highp vec4 DisplayResolution;
in highp vec2 v_texcoord0;
out vec4 o;
void main() {
  highp vec2 uv = (floor(v_texcoord0 * DisplayResolution.xy) + 0.5) / DisplayResolution.xy;
  o = vec4(textureLod(s_InputFinalColor, uv, 0.0).rgb, 0.0);
}`;

  // HDR -> displayable 8-bit (same Reinhard as the GSR perceptual space, then gamma 2.2).
  const VIEW_FS = `#version 300 es
precision highp float;
uniform highp sampler2D u_tex;
in highp vec2 v_texcoord0;
out vec4 o;
void main() {
  vec3 c = max(texelFetch(u_tex, ivec2(gl_FragCoord.xy), 0).rgb, vec3(0.0));
  c = c / (1.0 + c);
  o = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
}`;

  function halton(i, b) {
    let f = 1, r = 0;
    while (i > 0) { f /= b; r += f * (i % b); i = Math.floor(i / b); }
    return r;
  }

  window.runHarness = function (config) {
    const [W, H] = config.display;
    const ratio = config.scale;
    const w = Math.round(W * ratio), h = Math.round(H * ratio);
    const canvas = document.createElement('canvas');
    canvas.width = W; canvas.height = H;
    const gl = canvas.getContext('webgl2', { antialias: false, preserveDrawingBuffer: true });
    if (!gl) throw new Error('WebGL2 unavailable');
    if (!gl.getExtension('EXT_color_buffer_float')) throw new Error('EXT_color_buffer_float unavailable');

    const vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);

    function compile(type, src, label) {
      const s = gl.createShader(type);
      gl.shaderSource(s, src);
      gl.compileShader(s);
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) {
        throw new Error(`${label} compile failed:\n${gl.getShaderInfoLog(s)}`);
      }
      return s;
    }
    function program(fs, label) {
      const p = gl.createProgram();
      gl.attachShader(p, compile(gl.VERTEX_SHADER, VS, label + ' (vs)'));
      gl.attachShader(p, compile(gl.FRAGMENT_SHADER, fs, label));
      gl.bindAttribLocation(p, 0, 'a_pos');
      gl.linkProgram(p);
      if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(`${label} link failed: ${gl.getProgramInfoLog(p)}`);
      return p;
    }
    function target(tw, th, fmt = gl.RGBA16F, filter = gl.LINEAR) {
      const tex = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.texStorage2D(gl.TEXTURE_2D, 1, fmt, tw, th);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, filter);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, filter);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      const fbo = gl.createFramebuffer();
      gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
      if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) throw new Error('incomplete fbo');
      return { tex, fbo, w: tw, h: th };
    }
    function draw(prog, dst, uniforms = {}, textures = {}) {
      gl.useProgram(prog);
      gl.bindFramebuffer(gl.FRAMEBUFFER, dst.fbo);
      gl.viewport(0, 0, dst.w, dst.h);
      let unit = 0;
      for (const [name, tex] of Object.entries(textures)) {
        gl.activeTexture(gl.TEXTURE0 + unit);
        gl.bindTexture(gl.TEXTURE_2D, tex);
        gl.uniform1i(gl.getUniformLocation(prog, name), unit++);
      }
      for (const [name, v] of Object.entries(uniforms)) {
        const loc = gl.getUniformLocation(prog, name);
        if (loc === null) continue;
        if (typeof v === 'number') gl.uniform1f(loc, v);
        else if (v.length === 2) gl.uniform2fv(loc, v);
        else gl.uniform4fv(loc, v);
      }
      gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
      gl.enableVertexAttribArray(0);
      gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    }

    const viewProg = program(VIEW_FS, 'view');
    const view8 = target(W, H, gl.RGBA8, gl.NEAREST);
    function readView(tex) {
      draw(viewProg, view8, {}, { u_tex: tex });
      const px = new Uint8Array(W * H * 4);
      gl.readPixels(0, 0, W, H, gl.RGBA, gl.UNSIGNED_BYTE, px);
      return px;
    }
    function psnr(a, b) {
      let se = 0, n = 0;
      for (let i = 0; i < a.length; i += 4) {
        for (let c = 0; c < 3; c++) { const d = a[i + c] - b[i + c]; se += d * d; n++; }
      }
      const mse = se / n;
      return mse === 0 ? Infinity : 10 * Math.log10(255 * 255 / mse);
    }
    function toDataURL(px) {
      const c2 = document.createElement('canvas');
      c2.width = W; c2.height = H;
      const ctx = c2.getContext('2d');
      const img = ctx.createImageData(W, H);
      for (let y = 0; y < H; y++) {  // flip: GL rows are bottom-up
        img.data.set(px.subarray((H - 1 - y) * W * 4, (H - y) * W * 4), y * W * 4);
      }
      ctx.putImageData(img, 0, 0);
      return c2.toDataURL('image/png');
    }

    SCENE = config.scene;
    const { RENDER_FS, TRUTH_FS } = sceneShaders();
    const renderProg = program(RENDER_FS, 'render');
    const truthProg = program(TRUTH_FS, 'truth');
    const motionProg = program(MOTION_FS, 'motion');
    const bilinearProg = program(BILINEAR_FS, 'bilinear');
    const lowres = target(w, h, gl.RGBA16F, gl.LINEAR);
    const motion = target(w, h, gl.RGBA16F, gl.NEAREST);
    const truth = target(W, H);

    const pan = config.panPxPerFrame || [0, 0];
    const frames = config.frames || 1;
    const taau = config.taauParams || [1.0, 1.5, 1.0, 1.0];

    const methods = { bilinear: { prog: bilinearProg, temporal: false } };
    for (const [name, src] of Object.entries(config.upscalers)) {
      methods[name] = { prog: program(src, name), temporal: true };
    }
    for (const m of Object.values(methods)) {
      m.hist = [target(W, H), target(W, H)];
      m.cur = 0;
    }

    const results = {};
    const images = {};
    for (let f = 0; f < frames; f++) {
      const jitterOn = config.jitter !== false;
      const jx = jitterOn ? halton(f + 1, 2) - 0.5 : 0;
      const jy = jitterOn ? halton(f + 1, 3) - 0.5 : 0;
      const offset = [pan[0] * f, pan[1] * f];
      draw(renderProg, lowres, { u_jitter: [jx, jy], u_ratio: ratio, u_offset: offset });
      // content moves by -pan on screen when the camera offset increases by +pan
      draw(motionProg, motion, { u_motion: [f === 0 ? 0 : -pan[0] / W, f === 0 ? 0 : -pan[1] / H] });

      for (const [name, m] of Object.entries(methods)) {
        const prev = m.hist[m.cur], next = m.hist[1 - m.cur];
        draw(m.prog, next, {
          DisplayResolution: [W, H, 0, 0],
          RecipDisplayResolution: [1 / W, 1 / H, 0, 0],
          RenderResolution: [w, h, 0, 0],
          ResolutionRatiosAndFPEpsilon: [ratio, 1 / ratio, 1e-5, 0],
          SubPixelJitterAndValidHistory: [jx, jy, f === 0 ? 0 : 1, 0],
          TAAUpscalingParameters: taau,
        }, {
          s_InputFinalColor: lowres.tex,
          s_InputTAAHistory: prev.tex,
          s_InputBufferMotionVectors: motion.tex,
        });
        m.cur = 1 - m.cur;
      }
    }

    draw(truthProg, truth, { u_offset: [pan[0] * (frames - 1), pan[1] * (frames - 1)] });
    const truthPx = readView(truth.tex);
    images.truth = toDataURL(truthPx);
    for (const [name, m] of Object.entries(methods)) {
      const px = readView(m.hist[m.cur].tex);
      results[name] = psnr(px, truthPx);
      images[name] = toDataURL(px);
    }
    return { render: [w, h], display: [W, H], results, images };
  };
})();
