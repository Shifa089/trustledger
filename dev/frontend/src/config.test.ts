import { absoluteUrl } from './config'

describe('absoluteUrl', () => {
  const origin = 'https://demo.example.test'

  it('turns the live demo paths into URLs on the serving domain', () => {
    expect(absoluteUrl('/', origin)).toBe('https://demo.example.test')
    expect(absoluteUrl('/aml-api', origin)).toBe('https://demo.example.test/aml-api')
    expect(absoluteUrl('/auth/realms/demo', origin)).toBe('https://demo.example.test/auth/realms/demo')
  })

  it('keeps absolute URLs and drops trailing slashes', () => {
    expect(absoluteUrl('http://localhost:8080', origin)).toBe('http://localhost:8080')
    expect(absoluteUrl('http://localhost:8180/realms/trustledger/', origin)).toBe(
      'http://localhost:8180/realms/trustledger',
    )
    expect(absoluteUrl('/aml-api//', origin)).toBe('https://demo.example.test/aml-api')
  })
})
