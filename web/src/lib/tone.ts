const TONES = ['bg-salvia', 'bg-coral', 'bg-sol', 'bg-ceu', 'bg-lilas', 'bg-limao'] as const;

/** A cor de fundo sai do nome: o mesmo produto tem a mesma cor em toda a loja, sem guardar nada. */
export function toneOf(name: string): (typeof TONES)[number] {
  let hash = 162723;
  for (const letter of name) hash = (Math.imul(hash, 31) + letter.charCodeAt(0)) >>> 0;
  return TONES[(hash >>> 7) % TONES.length] ?? 'bg-salvia';
}
