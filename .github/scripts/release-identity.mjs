import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { readFileSync, writeFileSync, appendFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import { pathToFileURL } from 'node:url'

const signer = 'c9dc3ceb18da5e047615795eb1b78d4caeed585490582646d47e76105f72ee44'
const pkg = 'com.moustafamagdi.zrvhealth'
const run = (tool, ...args) => execFileSync(tool, args, { encoding: 'utf8' }).trim()

export function identity(version, source, badging, certificates, apk) {
  assert.match(version, /^\d+\.\d+\.\d+$/)
  assert.match(source, /^[0-9a-f]{40}$/)
  const [major, minor, patch] = version.split('.').map(Number)
  assert.ok(minor < 100 && patch < 100)
  const code = major * 10000 + minor * 100 + patch
  const fields = /^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'/m.exec(badging)
  assert.deepEqual(fields?.slice(1), [pkg, String(code), version])
  assert.doesNotMatch(badging, /testOnly/)
  const digests = [...certificates.matchAll(/certificate SHA-256 digest: ([\da-f]+)/gi)].map(m => m[1].toLowerCase())
  assert.deepEqual([...new Set(digests)], [signer])
  return { tag: 'v' + version + '-build' + code, source, package: pkg, code, version, signer,
    sha256: createHash('sha256').update(apk).digest('hex') }
}

export function verify(expected, actual, tag, revision) {
  assert.equal(tag, actual.tag)
  assert.equal(revision, actual.source)
  assert.deepEqual(expected, actual)
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [mode, apk, file] = process.argv.slice(2)
  const version = /^obdVersion=(\S+)/m.exec(readFileSync('gradle.properties', 'utf8'))[1]
  const source = run('git', 'rev-parse', 'HEAD')
  const actual = identity(version, source, run(process.env.AAPT, 'dump', 'badging', apk),
    run(process.env.APKSIGNER, 'verify', '--print-certs', apk), readFileSync(apk))
  const remote = run('git', 'ls-remote', '--tags', 'origin', 'refs/tags/' + actual.tag)
  if (mode === 'create') {
    assert.equal(source, process.env.GITHUB_SHA)
    assert.equal(remote, '', 'Refusing to reuse an existing release tag')
    writeFileSync(file, JSON.stringify(actual, null, 2) + '\n')
    appendFileSync(process.env.GITHUB_OUTPUT, 'tag=' + actual.tag + '\nsource=' + source + '\ndigest=' + actual.sha256 + '\n')
  } else {
    assert.equal(mode, 'verify')
    verify(JSON.parse(readFileSync(file, 'utf8')), actual, process.env.TAG, remote.split(/\s/)[0])
    assert.equal(actual.sha256, process.env.EXPECTED_DIGEST)
  }
  console.log(actual)
}
