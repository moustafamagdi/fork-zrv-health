import assert from 'node:assert/strict'
import test from 'node:test'
import { identity, verify } from './release-identity.mjs'

const apk = Buffer.from('fixture')
const badge = "package: name='com.moustafamagdi.zrvhealth' versionCode='21610' versionName='2.16.10'"
const cert = 'Signer #1 certificate SHA-256 digest: c9dc3ceb18da5e047615795eb1b78d4caeed585490582646d47e76105f72ee44'
const source = 'a'.repeat(40)
const build = (b = badge, c = cert) => identity('2.16.10', source, b, c, apk)
test('accepts only the fork package, signer and exact version', () => {
  assert.equal(build().tag, 'v2.16.10-build21610')
  for (const wrong of ['com.moustafamagdi.zrvhealth', '21610', '2.16.10'])
    assert.throws(() => build(badge.replace(wrong, 'wrong')))
  assert.throws(() => build(badge + ' testOnly'))
  assert.throws(() => build(badge, cert.slice(0, -1)))
})
test('missing, replaced or wrong-source candidates cannot pass', () => {
  const valid = build()
  verify(valid, valid, valid.tag, source)
  assert.throws(() => verify(valid, valid, '', source))
  assert.throws(() => verify(valid, valid, valid.tag, 'b'.repeat(40)))
  assert.throws(() => verify({ ...valid, sha256: 'different' }, valid, valid.tag, source))
})
