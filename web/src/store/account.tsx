import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Link, Navigate, Outlet, useLocation, useNavigate, useSearchParams } from 'react-router';
import { ApiError, get, post, put, setSession } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { DEMO } from '@/lib/demo';
import type { Profile } from '@/lib/types';
import { Field } from '@/ui/field';
import { Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';

/**
 * Só caminhos desta loja: um endereço de fora em `voltar` levaria a pessoa para outro site.
 * O navegador apaga TAB e quebra de linha da URL, então "/<tab>/site.com" vira "//site.com": controle nenhum passa.
 */
export const safeReturn = (target: string | null) => (target && /^\/(?![/\\])[^\p{Cc}]*$/u.test(target) ? target : '/');

export function RequireUser() {
  const { user, loading, unreachable, retry } = useAuth();
  const { pathname, search } = useLocation();
  if (loading) return <div className="margem py-16"><Loading /><div className="bloco h-72 max-w-3xl rounded-tecla" /></div>;
  if (!user && unreachable) return <div className="margem py-10"><Failure error={null} retry={retry} title="Sua conta não respondeu"><p className="basis-full text-grafite">Você continua com a sessão aberta. É só tentar de novo em instantes.</p></Failure></div>;
  if (!user) return <Navigate to={`/entrar?voltar=${encodeURIComponent(pathname + search)}`} replace />;
  return <Outlet />;
}

const values = (event: FormEvent<HTMLFormElement>) => {
  event.preventDefault();
  return Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>;
};
const fieldErrors = (error: unknown) => Object.fromEntries(error instanceof ApiError ? error.errors.map(item => [item.field, item.message]) : []);

function FormError({ error }: { error: unknown }) {
  if (!error || Object.keys(fieldErrors(error)).length) return null;
  return <p role="alert" className="border-l-3 border-esc pl-4">{error instanceof ApiError ? error.message : 'Algo falhou. Tente de novo.'}</p>;
}

function Sheet({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="margem grid items-start gap-10 pt-10 pb-16 lg:grid-cols-[1fr_minmax(0,34rem)] lg:gap-16 lg:pt-14 lg:pb-24">
      <h1 className="titulo text-[clamp(4rem,12vw,12rem)]">{title}</h1>
      <div className="rounded-placa bg-white p-5 sm:p-9">{children}</div>
    </div>
  );
}

export function Login() {
  useTitle('Entrar');
  const { login, user } = useAuth();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const target = safeReturn(params.get('voltar'));
  const enter = useMutation({
    mutationFn: ({ email = '', password = '' }: Record<string, string>) => login(email, password),
    onSuccess: signed => navigate(target === '/' && signed.roles.includes('ADMIN') ? '/admin' : target, { replace: true }),
  });
  if (user && !enter.isPending && !enter.isSuccess) return <Navigate to={target} replace />;
  return (
    <Sheet title="Entrar">
      <form className="grid gap-5" onSubmit={event => enter.mutate(values(event))}>
        {target === '/checkout' && <p className="text-lg">Entre para reservar os itens do carrinho.</p>}
        <Field label="E-mail" name="email" type="email" autoComplete="username" required error={fieldErrors(enter.error).email} />
        <Field label="Senha" name="password" type="password" autoComplete="current-password" required error={fieldErrors(enter.error).password} />
        <FormError error={enter.error} />
        <button type="submit" className="tecla mt-2" disabled={enter.isPending}>{enter.isPending ? 'Entrando' : 'Entrar'}</button>
        <p>Primeira vez aqui? <Link className="elo" to={`/criar-conta?voltar=${encodeURIComponent(target)}`}>Criar conta</Link></p>
      </form>
    </Sheet>
  );
}

const PASSWORD_HINT = 'Pelo menos 8 caracteres, com uma letra maiúscula, um número e um símbolo como ! ou @.';

export function Register() {
  useTitle('Criar conta');
  const { login } = useAuth();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const target = safeReturn(params.get('voltar'));
  const create = useMutation({
    mutationFn: async ({ name, email = '', password = '', phone }: Record<string, string>) => {
      await post('/auth/register', { name, email, password, phone: phone?.replace(/\D/g, '') || null });
      await login(email, password);
    },
    onSuccess: () => navigate(target, { replace: true }),
  });
  const errors = fieldErrors(create.error);
  const taken = create.error instanceof ApiError && create.error.code === 'EMAIL_ALREADY_REGISTERED';
  return (
    <Sheet title="Criar conta">
      <form className="grid gap-5" onSubmit={event => create.mutate(values(event))}>
        <Field label="Nome" name="name" autoComplete="name" required maxLength={120} error={errors.name} />
        <Field label="E-mail" name="email" type="email" autoComplete="username" required error={errors.email} />
        <Field label="Telefone (opcional)" name="phone" type="tel" autoComplete="tel-national" hint="Com DDD, só números." error={errors.phone} />
        <Field label="Senha" name="password" type="password" autoComplete="new-password" required minLength={8} hint={PASSWORD_HINT} error={errors.password} />
        {taken ? <p role="alert" className="border-l-3 border-esc pl-4">Esse e-mail já tem conta. <Link className="elo" to={`/entrar?voltar=${encodeURIComponent(target)}`}>Entrar</Link></p> : <FormError error={create.error} />}
        <button type="submit" className="tecla mt-2" disabled={create.isPending}>{create.isPending ? 'Criando' : 'Criar conta'}</button>
        <p>Já tem conta? <Link className="elo" to={`/entrar?voltar=${encodeURIComponent(target)}`}>Entrar</Link></p>
      </form>
    </Sheet>
  );
}

export function Account() {
  useTitle('Minha conta');
  const { logout } = useAuth();
  const navigate = useNavigate();
  const profile = useQuery({ queryKey: ['me', 'profile'], queryFn: ({ signal }) => get<Profile>('/users/me', { auth: true, signal }) });
  return (
    <Sheet title="Conta">
      {profile.isPending ? <><Loading /><div className="bloco h-60 rounded-tecla" /></>
        : profile.isError ? <Failure error={profile.error} retry={() => void profile.refetch()} title="Seus dados não abriram" />
        : (
          <div className="grid gap-14">
            <ProfileForm profile={profile.data} />
            {!DEMO && <PasswordForm />}
            <div>
              <button type="button" className="tecla bg-papel text-tinta" onClick={() => void logout(() => void navigate('/', { flushSync: true })).catch(() => undefined)}>Sair de todos os aparelhos</button>
            </div>
          </div>
        )}
    </Sheet>
  );
}

function ProfileForm({ profile }: { profile: Profile }) {
  const client = useQueryClient();
  const save = useMutation({
    mutationFn: ({ name, phone }: Record<string, string>) => put<Profile>('/users/me', { name, phone: phone?.replace(/\D/g, '') || null }, { auth: true }),
    onSuccess: data => client.setQueryData(['me', 'profile'], data),
  });
  const errors = fieldErrors(save.error);
  return (
    <form className="grid gap-5" onSubmit={event => save.mutate(values(event))}>
      <Field label="E-mail" value={profile.email} readOnly className="[&_input]:bg-papel" />
      <Field label="Nome" name="name" defaultValue={profile.name} autoComplete="name" required error={errors.name} />
      <Field label="Telefone" name="phone" type="tel" defaultValue={profile.phone ?? ''} autoComplete="tel-national" error={errors.phone} />
      <FormError error={save.error} />
      <div className="flex items-center gap-4">
        <button type="submit" className="tecla" disabled={save.isPending}>Salvar dados</button>
        <span role="status">{save.isSuccess && 'Dados salvos.'}</span>
      </div>
    </form>
  );
}

function PasswordForm() {
  const [open, setOpen] = useState(false);
  const navigate = useNavigate();
  const change = useMutation({
    mutationFn: ({ currentPassword, newPassword }: Record<string, string>) => put('/users/me/password', { currentPassword, newPassword }, { auth: true }),
    onSuccess: () => {
      // A troca encerra todas as sessões, inclusive esta.
      setSession(null);
      void navigate('/entrar');
    },
  });
  const errors = fieldErrors(change.error);
  if (!open) return <div><button type="button" className="elo py-2" onClick={() => setOpen(true)}>Trocar a senha</button></div>;
  return (
    <form className="grid gap-5" onSubmit={event => change.mutate(values(event))}>
      <Field label="Senha atual" name="currentPassword" type="password" autoComplete="current-password" required error={errors.currentPassword} />
      <Field label="Senha nova" name="newPassword" type="password" autoComplete="new-password" required minLength={8} hint={`${PASSWORD_HINT} Você vai precisar entrar de novo.`} error={errors.newPassword} />
      <FormError error={change.error} />
      <button type="submit" className="tecla" disabled={change.isPending}>Trocar a senha</button>
    </form>
  );
}
