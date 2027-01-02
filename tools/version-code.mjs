#!/usr/bin/env node
// Derive Android versionName/versionCode from a semver tag.
// versionCode = MAJOR*10000 + MINOR*100 + PATCH, so each part must be 0-99.
//
// usage: node tools/version-code.mjs 1.4.2
// prints: versionName=1.4.2
//         versionCode=10402

const input = process.argv[2];
if (!input || !/^\d+\.\d+\.\d+$/.test(input)) {
  console.error("usage: node tools/version-code.mjs <MAJOR.MINOR.PATCH>");
  process.exit(1);
}

const [major, minor, patch] = input.split(".").map(Number);
if ([major, minor, patch].some((part) => part > 99)) {
  console.error("each semver part must be 0-99 for the MAJOR*10000+MINOR*100+PATCH scheme");
  process.exit(1);
}

console.log(`versionName=${input}`);
console.log(`versionCode=${major * 10000 + minor * 100 + patch}`);
