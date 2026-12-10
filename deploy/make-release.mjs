// サーバーに送る一式を build/release/ に集める（build/ は Git に入れない）。
// 先に、backend で ./gradlew bootJar、frontend で npm run build をする。
// 使い方（リポジトリの一番上で）: node deploy/make-release.mjs
import { cpSync, existsSync, mkdirSync, rmSync } from 'node:fs'

const files = [
  ['backend/build/libs/inquiry-backend-0.0.1.jar', 'inquiry.jar'],
  ['frontend/dist', 'dist'],
  ['deploy/setup.sh', 'setup.sh'],
  ['deploy/nginx.conf', 'nginx.conf'],
  ['deploy/inquiry.service', 'inquiry.service'],
]
const missing = files.filter(([from]) => !existsSync(from))
if (missing.length > 0) {
  console.error('ありません:', missing.map(([from]) => from).join(', '))
  process.exit(1)
}
rmSync('build/release', { recursive: true, force: true })
mkdirSync('build/release', { recursive: true })
for (const [from, to] of files) cpSync(from, `build/release/${to}`, { recursive: true })
console.log('build/release に集めました:', files.map(([, to]) => to).join(', '))
