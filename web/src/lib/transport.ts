/** Única saída para a rede. O build de demonstração troca este arquivo por src/demo/transport.ts. */
export const transport: typeof fetch = (input, init) => fetch(input, init);
