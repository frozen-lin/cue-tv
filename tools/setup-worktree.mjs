// 子智能体 worktree 初始化钩子。
//
// 并行 worktree 默认是干净检出，缺少本机专有配置与依赖目录：
// - local.properties 携带 Android SDK 路径，不纳入版本控制；
// - web/node_modules 体积大且重建慢。
// 这里把它们从主检出复制/链接进 worktree，避免每个子智能体重复安装。
import fs from "node:fs";
import path from "node:path";

function readStdin() {
  return new Promise((resolve, reject) => {
    let data = "";
    process.stdin.setEncoding("utf8");
    process.stdin.on("data", (chunk) => (data += chunk));
    process.stdin.on("end", () => resolve(data));
    process.stdin.on("error", reject);
  });
}

async function main() {
  const raw = await readStdin();
  const input = JSON.parse(raw);
  const { repoRoot, worktreePath } = input;

  const syntheticPaths = [];

  const localProperties = path.join(repoRoot, "local.properties");
  if (fs.existsSync(localProperties)) {
    fs.copyFileSync(localProperties, path.join(worktreePath, "local.properties"));
    syntheticPaths.push("local.properties");
  }

  // 用目录 junction 共享前端依赖，Windows 下无需管理员权限。
  const sourceModules = path.join(repoRoot, "web", "node_modules");
  const targetModules = path.join(worktreePath, "web", "node_modules");
  if (fs.existsSync(sourceModules) && !fs.existsSync(targetModules)) {
    fs.symlinkSync(sourceModules, targetModules, "junction");
    syntheticPaths.push("web/node_modules");
  }

  process.stdout.write(JSON.stringify({ syntheticPaths }));
}

main().catch((error) => {
  console.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
});
