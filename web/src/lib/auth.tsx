import { createContext, use, useEffect, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { mayHaveSession, onSession, post, refreshSession, setSession } from './api';
import type { Session, SignedInUser } from './types';

interface Auth {
  user: SignedInUser | null;
  /** Verdadeiro enquanto ainda não sabemos se há sessão. */
  loading: boolean;
  isAdmin: boolean;
  /** Havia sessão, mas o serviço de contas não respondeu. */
  unreachable: boolean;
  retry(): void;
  login(email: string, password: string): Promise<SignedInUser>;
  /** `leave` roda com a sessão encerrada no servidor e ainda aberta na tela, para sair de uma página protegida. */
  logout(leave?: () => void): Promise<void>;
}

const AuthContext = createContext<Auth | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<SignedInUser | null>(null);
  const [loading, setLoading] = useState(mayHaveSession);
  const [unreachable, setUnreachable] = useState(false);
  const client = useQueryClient();

  useEffect(() => {
    const stop = onSession(session => {
      setUser(session?.user ?? null);
      setUnreachable(false);
      // Nada de um usuário pode sobrar para o próximo.
      if (!session) client.removeQueries({ predicate: query => query.queryKey[0] === 'me' || query.queryKey[0] === 'admin' });
    });
    if (mayHaveSession()) refreshSession().catch(() => setUnreachable(true)).finally(() => setLoading(false));
    return stop;
  }, [client]);

  const auth: Auth = {
    user,
    loading,
    isAdmin: user?.roles.includes('ADMIN') ?? false,
    unreachable,
    retry() {
      setLoading(true);
      refreshSession().catch(() => setUnreachable(true)).finally(() => setLoading(false));
    },
    async login(email, password) {
      const session = await post<Session>('/auth/login', { email, password });
      setSession(session);
      return session.user;
    },
    async logout(leave) {
      try {
        await post('/auth/logout', undefined, { auth: true });
      } finally {
        leave?.();
        setSession(null);
      }
    },
  };
  return <AuthContext value={auth}>{children}</AuthContext>;
}

export function useAuth() {
  const auth = use(AuthContext);
  if (!auth) throw new Error('useAuth fora do AuthProvider');
  return auth;
}
