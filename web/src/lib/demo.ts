/** Verdadeiro só em `npm run build:demo`: a loja roda sem API, com dados de exemplo. */
export const DEMO = import.meta.env.MODE === 'demo';
