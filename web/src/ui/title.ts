import { useEffect } from 'react';

export function useTitle(title?: string) {
  useEffect(() => {
    document.title = title ? `${title} | tátil` : 'tátil: coisas boas de tocar e de ouvir';
  }, [title]);
}
