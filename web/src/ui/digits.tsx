/** Número em que só os dígitos que mudam se movem. */
export function Digits({ value, label }: { value: string; label?: string }) {
  return (
    <span className="numero inline-flex">
      <span className="sr-only">{label ?? value}</span>
      <span aria-hidden="true" className="inline-flex">
        {[...value].map((char, index) =>
          /\d/.test(char) ? (
            // Conta da direita, para as unidades continuarem as mesmas quando o número encurta.
            <span className="digito" key={value.length - index}>
              <span style={{ transform: `translateY(-${Number(char)}em)` }}>
                {[...'0123456789'].map(digit => <span key={digit} className="block h-[1em]">{digit}</span>)}
              </span>
            </span>
          ) : (
            <span key={value.length - index} className="leading-none">{char}</span>
          ),
        )}
      </span>
    </span>
  );
}
