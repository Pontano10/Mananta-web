import { esNavegable } from './navegador';

describe('esNavegable', () => {
  const origen = 'https://mananta.example.test';

  it('acepta direcciones relativas y http(s)', () => {
    expect(esNavegable('/', origen)).toBe(true);
    expect(esNavegable('https://id.example.test/auth-server/logout?x=1', origen)).toBe(true);
    expect(esNavegable('http://localhost:9000/auth-server/logout', origen)).toBe(true);
  });

  it('rechaza otros esquemas', () => {
    expect(esNavegable('javascript:alert(1)', origen)).toBe(false);
    expect(esNavegable('data:text/html,hola', origen)).toBe(false);
  });
});
