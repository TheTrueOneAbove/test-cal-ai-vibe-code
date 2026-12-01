// Procedural Minecraft-like pixel-art test scene used by the in-app preview and the quality
// harness. p is in display pixels (origin bottom-left). HDR: the sun and torch exceed 1.0.
// Requires a highp float context and declares uniform u_offset (camera pan in display px).
highp float hash(highp vec2 p) {
  p = fract(p * vec2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}
uniform highp vec2 u_offset; // camera pan in display px
vec3 blockTexel(highp vec2 blockId, highp vec2 texel, int kind) {
  float n = hash(blockId * 17.0 + texel);
  if (kind == 0) { // grass
    vec3 c = mix(vec3(0.20, 0.45, 0.12), vec3(0.35, 0.65, 0.20), n);
    if (texel.y > 12.0 && hash(texel + blockId) > 0.4) c *= 0.75;
    return c;
  } else if (kind == 1) { // dirt
    return mix(vec3(0.35, 0.22, 0.12), vec3(0.50, 0.34, 0.20), n);
  } else if (kind == 2) { // stone with cracks
    vec3 c = mix(vec3(0.42), vec3(0.58), n);
    if (abs(texel.x - texel.y * 0.7 - 3.0) < 0.8) c *= 0.5;
    return c;
  }
  // ore
  vec3 c = mix(vec3(0.42), vec3(0.55), n);
  if (hash(floor(texel / 3.0) + blockId) > 0.75) c = vec3(0.95, 0.80, 0.25);
  return c;
}
vec3 scene(highp vec2 p) {
  p += u_offset;
  // sky with HDR sun
  vec3 col = mix(vec3(0.45, 0.65, 1.0), vec3(0.15, 0.35, 0.85), clamp((p.y - 300.0) / 400.0, 0.0, 1.0));
  highp float sun = length(p - vec2(760.0, 560.0));
  if (sun < 40.0) col = vec3(8.0, 7.0, 5.0);
  // terrain: 48px blocks with 16x16 nearest-filtered textures (3 display px per texel)
  highp float ground = 300.0 + 48.0 * floor(3.0 * sin(floor(p.x / 48.0) * 0.7) + 1.5);
  if (p.y < ground) {
    highp vec2 blockId = floor(p / 48.0);
    highp vec2 texel = floor(mod(p, 48.0) / 3.0);
    highp float depth = (ground - p.y) / 48.0;
    int kind = depth < 1.0 ? 0 : (depth < 2.0 ? 1 : (hash(blockId) > 0.85 ? 3 : 2));
    col = blockTexel(blockId, texel, kind);
    // a little ambient occlusion at block borders
    highp vec2 e = abs(mod(p, 48.0) - 24.0);
    col *= 0.85 + 0.15 * step(max(e.x, e.y), 22.5);
  }
  // rotated crate (diagonal edges)
  highp vec2 r = p - vec2(420.0, 420.0);
  float a = 0.3;
  r = mat2(cos(a), -sin(a), sin(a), cos(a)) * r;
  if (max(abs(r.x), abs(r.y)) < 60.0) {
    col = mix(vec3(0.55, 0.36, 0.18), vec3(0.65, 0.45, 0.25), hash(floor(r / 7.5) + 3.0));
    if (min(abs(r.x), abs(r.y)) < 3.0 || abs(abs(r.x) - 57.0) < 3.0 || abs(abs(r.y) - 57.0) < 3.0) col *= 0.55;
  }
  // fence posts: thin vertical and slanted lines
  for (int i = 0; i < 6; i++) {
    float x = 120.0 + float(i) * 22.0;
    if (abs(p.x - x - (p.y - 380.0) * 0.12 * float(i - 2)) < 1.25 && p.y > 330.0 && p.y < 520.0) col = vec3(0.25, 0.18, 0.10);
  }
  // HDR torch
  if (length(p - vec2(620.0, 380.0)) < 6.0) col = vec3(12.0, 8.0, 3.0);
  // text-like high-frequency pattern
  highp vec2 t = p - vec2(560.0, 470.0);
  if (t.x > 0.0 && t.x < 160.0 && t.y > 0.0 && t.y < 24.0) {
    highp vec2 g = floor(t / 2.0);
    col = hash(floor(g / vec2(5.0, 12.0)) + g.y * 0.01) > 0.5 && mod(g.x, 5.0) < 4.0 ? vec3(1.0) : vec3(0.05);
  }
  return col;
}