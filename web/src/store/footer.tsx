import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { useAuth } from '@/lib/auth';
import { DEMO } from '@/lib/demo';

const LETTERS = [...'tátil'];
const LOOK = ['bg-coral', 'bg-sol rounded-full', 'bg-ceu', 'bg-lilas rounded-tl-full', 'bg-limao rounded-br-full'];
const plain = (letter: string) => letter.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();

/** O nome da loja em cinco peças. Giram com o ponteiro e quando a mesma letra é digitada. */
function Wordmark() {
  const [pressed, setPressed] = useState<string | null>(null);
  useEffect(() => {
    const down = (event: KeyboardEvent) => {
      if (!(event.target instanceof HTMLElement && event.target.closest('input, textarea, select'))) setPressed(plain(event.key));
    };
    const up = () => setPressed(null);
    window.addEventListener('keydown', down);
    window.addEventListener('keyup', up);
    return () => {
      window.removeEventListener('keydown', down);
      window.removeEventListener('keyup', up);
    };
  }, []);
  return (
    <div aria-hidden="true" className="grid grid-cols-5">
      {LETTERS.map((letter, index) => (
        <span key={index} className={`grid aspect-square place-items-center text-tinta transition-transform duration-500 ease-saida hover:rotate-90 ${LOOK[index]} ${pressed === plain(letter) ? 'rotate-90' : ''}`}>
          <span className="titulo pb-[0.12em] text-[15vw]">{letter}</span>
        </span>
      ))}
    </div>
  );
}

export function Footer() {
  const { user, isAdmin } = useAuth();
  const links = 'grid gap-1 content-start';
  const link = 'w-fit py-1 hover:underline underline-offset-4';
  return (
    <footer className="sobre-tinta overflow-clip bg-tinta pt-16 text-papel">
      <div className="grid gap-16">
        <div className="margem grid grid-cols-2 gap-8 md:grid-cols-[2fr_1fr_1fr]">
          <p className="col-span-2 max-w-sm text-nevoa md:col-span-1">
            Projeto de estudo. Os produtos e as avaliações são de demonstração, o pagamento é simulado e nenhum cartão é pedido.
          </p>
          <nav aria-label="Loja" className={links}>
            <Link className={link} to="/produtos">Todos os produtos</Link>
            <Link className={link} to="/produtos?ordem=newest">Novidades</Link>
            {DEMO ? <Link className={link} to="/creditos">Créditos das fotos</Link> : <Link className={link} to="/saude">Situação da loja</Link>}
          </nav>
          <nav aria-label="Conta" className={links}>
            <Link className={link} to={user ? '/pedidos' : '/entrar'}>{user ? 'Meus pedidos' : 'Entrar'}</Link>
            {(user || !DEMO) && <Link className={link} to={user ? '/conta' : '/criar-conta'}>{user ? 'Minha conta' : 'Criar conta'}</Link>}
            {isAdmin && <Link className={link} to="/admin">Painel</Link>}
          </nav>
        </div>
        <Wordmark />
      </div>
    </footer>
  );
}
