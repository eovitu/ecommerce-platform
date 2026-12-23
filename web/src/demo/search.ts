const plain = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
const words = (text: string) => plain(text).match(/[\p{L}\p{N}]+/gu) ?? [];

/** Trocas, sobras, faltas e letras vizinhas invertidas entre duas palavras. */
export function distance(a: string, b: string) {
  const rows = Array.from({ length: a.length + 1 }, (_, i) => Array.from({ length: b.length + 1 }, (_, j) => (i === 0 ? j : j === 0 ? i : 0)));
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      let best = Math.min(rows[i - 1]![j]! + 1, rows[i]![j - 1]! + 1, rows[i - 1]![j - 1]! + cost);
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) best = Math.min(best, rows[i - 2]![j - 2]! + 1);
      rows[i]![j] = best;
    }
  }
  return rows[a.length]![b.length]!;
}
const slack = (word: string) => (word.length < 3 ? 0 : word.length < 6 ? 1 : 2);

/** 3 para o começo da palavra, 1 para erro de digitação, 0 quando não casa. */
function fit(term: string, candidates: string[]) {
  if (candidates.some(word => word.startsWith(term))) return 3;
  return candidates.some(word => distance(term, word) <= slack(term)) ? 1 : 0;
}

export function score(query: string, name: string, others: string) {
  const terms = words(query);
  const own = words(name);
  const rest = words(others);
  let total = 0;
  for (const term of terms) {
    const inName = fit(term, own) * 2;
    // Fora do nome só vale o começo exato, para uma palavra parecida na descrição não trazer o produto errado.
    const elsewhere = term.length > 2 && rest.some(word => word.startsWith(term)) ? 1 : 0;
    if (!inName && !elsewhere) return 0;
    total += Math.max(inName, elsewhere);
  }
  return total;
}
