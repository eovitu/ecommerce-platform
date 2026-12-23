import { useState } from 'react';
import { Navigate, useNavigate, useSearchParams } from 'react-router';
import data from 'virtual:demo-data';
import { useAuth } from '@/lib/auth';
import { safeReturn } from '@/store/account';
import { useTitle } from '@/ui/title';

export function Enter() {
  useTitle('Entrar');
  const { login, user } = useAuth();
  const [params] = useSearchParams();
  const [entering, setEntering] = useState(false);
  const navigate = useNavigate();
  const target = safeReturn(params.get('voltar'));
  if (user && !entering) return <Navigate to={target} replace />;
  return (
    <div className="margem grid gap-10 py-10 lg:grid-cols-2 lg:gap-16 lg:py-14">
      <h1 className="titulo text-[clamp(4rem,12vw,12rem)]">Entrar</h1>
      <div className="grid content-start gap-5 rounded-placa bg-white p-5 sm:p-9">
        <p className="text-lg">Aqui você entra como Marina, uma cliente de exemplo. Não precisa de e-mail nem de senha.</p>
        <button type="button" className="tecla" onClick={() => {
          setEntering(true);
          void login('', '').then(() => navigate(target, { replace: true }));
        }}>Entrar como Marina</button>
        <p className="text-grafite">Os pedidos de teste ficam só nesta aba e somem quando você a fecha.</p>
      </div>
    </div>
  );
}

export function Credits() {
  useTitle('Créditos das fotos');
  return (
    <div className="margem max-w-5xl py-10 lg:py-16">
      <h1 className="titulo text-[clamp(3rem,8vw,7.5rem)]">Créditos das fotos</h1>
      <p className="mt-6 max-w-2xl text-lg">As fotos são do Unsplash, usadas sob a <a className="elo" href="https://unsplash.com/license" target="_blank" rel="noreferrer">licença do Unsplash</a>. O fundo das fotos de produto foi recortado. As marcas que aparecem pertencem aos donos delas; nomes e preços são inventados.</p>
      <ul className="mt-10 rounded-placa bg-white px-5 py-2 sm:px-8">
        {data.credits.map(credit => (
          <li key={credit.url} className="flex flex-wrap justify-between gap-x-6 gap-y-1 border-b border-risca py-4 last:border-0">
            <span className="font-medium">{data.products.find(product => product.slug === credit.use)?.name ?? 'Foto do início'}</span>
            <a className="elo break-all" href={credit.url} target="_blank" rel="noreferrer">{credit.name}</a>
          </li>
        ))}
      </ul>
    </div>
  );
}
