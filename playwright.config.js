const fs = require("node:fs");
const path = require("node:path");
const { parseEnv } = require("node:util");

const envFile = path.join(__dirname, ".env");
if (fs.existsSync(envFile)) {
  const localValues = parseEnv(fs.readFileSync(envFile, "utf8"));
  for (const key of ["DEMO_USERNAME", "DEMO_PASSWORD"]) {
    if (!process.env[key] && localValues[key]) process.env[key] = localValues[key];
  }
}

const port = process.env.SERVER_PORT || "18080";
const baseURL = process.env.PLAYWRIGHT_BASE_URL || `http://localhost:${port}`;
const base = new URL(baseURL);
const localHosts = new Set(["localhost", "127.0.0.1", "::1"]);
if (base.protocol !== "http:" || !localHosts.has(base.hostname) || base.username || base.password) {
  throw new Error("Playwrightは認証情報を含まないlocalhost URLのみ利用できます。");
}

module.exports = {
  testDir: "./tests",
  testMatch: "**/*.spec.js",
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  workers: 1,
  reporter: "list",
  outputDir: "test-results",
  use: {
    baseURL: base.origin,
    browserName: "chromium",
    headless: true,
    screenshot: "off",
    video: "off",
    trace: "off",
    acceptDownloads: false
  }
};
