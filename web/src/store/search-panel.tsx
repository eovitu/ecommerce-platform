import { useQuery } from '@tanstack/react-query';
import { useDeferredValue, useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { useNavigate } from 'react-router';
import { get, query } from '@/lib/api';
import { useCategories } from '@/lib/queries';
import { Panel } from '@/ui/panel';

export function SearchPanel({ open, onClose }: { open: boolean; onClose(): void }) {
  const [text, setText] = useState('');
  const [active, setActive] = useState(-1);
  const [settled, setSettled] = useState('');
  const input = useRef<HTMLInputElement>(null);
  const navigate = useNavigate();
  const listId = useId();
  const categories = useCategories();
  const term = useDeferredValue(settled);

  useEffect(() => {
    const timer = setTimeout(() => setSettled(text.trim()), 140);
    return () => clearTimeout(timer);
  }, [text]);
  useEffect(() => {
    if (open) input.current?.focus();
  }, [open]);

  const suggestions = useQuery({
    queryKey: ['suggest', term],
    queryFn: ({ signal }) => get<{ items: { id: string; name: string }[] }>(`/search/suggest${query({ q: term })}`, { signal }).then(r => r.items),
    enabled: open && term.length > 1,
    placeholderData: previous => previous,
    retry: false,
  });
  const items = text.trim().length > 1 ? (suggestions.data ?? []) : [];
  const go = (path: string) => {
    onClose();
    void navigate(path);
  };
  const submit = () => {
    const chosen = items[active];
    if (chosen) go(`/produtos/${chosen.id}`);
    else if (text.trim()) go(`/produtos${query({ q: text.trim() })}`);
  };
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    event.preventDefault();
    const step = event.key === 'ArrowDown' ? 1 : -1;
    // -1 é o próprio campo, então a volta passa por ele.
    setActive(current => ((current + 1 + step + items.length + 1) % (items.length + 1)) - 1);
  };

  return (
    <Panel open={open} onClose={() => { setText(''); setActive(-1); onClose(); }} kind="cortina" label="Buscar">
      <div className="margem flex h-16 items-center justify-between">
        <span className="titulo text-[1.75rem]">tátil</span>
        <button type="button" className="rotulo -mr-2 min-h-11 px-2" onClick={onClose}>Fechar</button>
      </div>
      <form
        role="search"
        className="margem pt-[6vh]"
        onSubmit={event => {
          event.preventDefault();
          submit();
        }}
      >
        <input
          ref={input}
          type="text"
          enterKeyHint="search"
          role="combobox"
          aria-label="Buscar produtos"
          aria-expanded={items.length > 0}
          aria-controls={listId}
          aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
          aria-autocomplete="list"
          autoComplete="off"
          maxLength={100}
          placeholder="o que você procura?"
          className="titulo w-full border-b border-grafite bg-transparent pb-[0.14em] text-[clamp(2rem,7.5vw,6.5rem)] outline-none placeholder:text-[#7b807d] focus:border-papel"
          value={text}
          onChange={event => {
            setText(event.target.value);
            setActive(-1);
          }}
          onKeyDown={onKeyDown}
        />
        <ul id={listId} role="listbox" aria-label="Sugestões" className="mt-6 grid">
          {items.map((item, index) => (
            <li
              key={item.id}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={index === active}
              className="cursor-pointer rounded-tecla px-3 py-2.5 text-xl -mx-3 aria-selected:bg-papel aria-selected:text-tinta"
              onMouseMove={() => setActive(index)}
              onClick={() => go(`/produtos/${item.id}`)}
            >
              {item.name}
            </li>
          ))}
        </ul>
        {text.trim().length > 1 && (
          <button type="submit" className="mt-4 py-2 text-nevoa hover:text-papel">Ver todos os resultados de “{text.trim()}”</button>
        )}
        {suggestions.isError && <p role="status" className="mt-4 max-w-md text-nevoa">As sugestões estão fora do ar agora. Você pode navegar pelas categorias.</p>}
        {(text.trim().length < 2 || suggestions.isError) && (
          <div className="mt-8 flex flex-wrap gap-3">
            {categories.data?.map(category => (
              <button key={category.id} type="button" className="tecla tecla-papel tecla-pequena" onClick={() => go(`/produtos?categoria=${category.id}`)}>{category.name}</button>
            ))}
          </div>
        )}
      </form>
    </Panel>
  );
}
