import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useId, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { ApiError, get, post, put } from '@/lib/api';
import { useCategories } from '@/lib/queries';
import type { Product, ProductImage } from '@/lib/types';
import { toneOf } from '@/lib/tone';
import { Field } from '@/ui/field';
import { Photo } from '@/ui/photo';
import { Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { Heading, RowsSkeleton, Section } from './parts';

export function ProductEditor() {
  const { id } = useParams();
  const product = useQuery({ queryKey: ['admin', 'product', id], queryFn: ({ signal }) => get<Product>(`/admin/products/${id}`, { auth: true, signal }), enabled: !!id, refetchOnWindowFocus: false });
  useTitle(id ? (product.data?.name ?? 'Produto') : 'Novo produto');
  return (
    <>
      <Link to="/admin/produtos" className="elo mb-4 ml-1 inline-block">Todos os produtos</Link>
      <Heading title={id ? (product.data?.name ?? 'Produto') : 'Novo produto'} />
      {id && product.isPending ? <RowsSkeleton rows={5} />
        : id && !product.data ? <Failure error={product.error} retry={() => void product.refetch()} title="O produto não abriu" />
        // A versão na chave recomeça o formulário quando o produto muda no servidor.
        : <Editor key={`${id}-${product.data?.version}`} product={product.data} />}
    </>
  );
}

/** Aceita "1.234,56", "1.234", "1234,56" e "1234.56". Ponto seguido de três dígitos é milhar, como se escreve aqui. */
export function parsePrice(text: string) {
  const clean = text.replace(/[R$\s]/g, '');
  const normal = clean.includes(',') || /^\d{1,3}(\.\d{3})+$/.test(clean) ? clean.replaceAll('.', '').replace(',', '.') : clean;
  return /^\d{1,7}(\.\d{1,2})?$/.test(normal) && Number(normal) > 0 ? Number(normal).toFixed(2) : null;
}

function Editor({ product }: { product?: Product }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const categories = useCategories();
  const [images, setImages] = useState<ProductImage[]>(product?.images ?? []);
  const [priceError, setPriceError] = useState<string>();
  const descriptionId = useId();
  const archived = product?.status === 'ARCHIVED';

  const store = (saved: Product) => {
    client.setQueryData(['admin', 'product', saved.id], saved);
    for (const queryKey of [['admin', 'products'], ['admin', 'stock'], ['products'], ['product', saved.id], ['search']]) void client.invalidateQueries({ queryKey });
  };
  const save = useMutation({
    mutationFn: (body: object) => (product ? put<Product>(`/admin/products/${product.id}`, { ...body, version: product.version }, { auth: true }) : post<Product>('/admin/products', body, { auth: true })),
    onSuccess: saved => {
      store(saved);
      if (!product) void navigate(`/admin/produtos/${saved.id}`, { replace: true });
    },
  });
  const archive = useMutation({ mutationFn: () => post<Product>(`/admin/products/${product?.id}/archive`, undefined, { auth: true }), onSuccess: store });
  const [archiving, setArchiving] = useState(false);
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const price = parsePrice(String(form.get('price')));
    if (!price) return setPriceError('Informe um preço como 349,90.');
    setPriceError(undefined);
    save.mutate({ name: form.get('name'), description: form.get('description'), price, categoryIds: form.getAll('categoryIds'), images });
  };
  const failure = save.error instanceof ApiError ? save.error : null;
  const errors = Object.fromEntries(failure?.errors.map(item => [item.field.replace(/\[.*/, ''), item.message]) ?? []);

  return (
    <div className="grid items-start gap-3 xl:grid-cols-2">
      <form className="grid min-w-0 content-start gap-5 rounded-placa bg-white p-5 sm:p-7" onSubmit={submit}>
        {archived && <p className="rounded-tecla bg-sol p-4">Este produto está arquivado e não aparece na loja.</p>}
        <Field label="Nome" name="name" defaultValue={product?.name} required minLength={2} maxLength={120} disabled={archived} error={errors.name} />
        <div>
          <label htmlFor={descriptionId} className="rotulo mb-1.5 block text-[0.9375rem]">Descrição</label>
          <textarea id={descriptionId} name="description" rows={5} required minLength={5} maxLength={500} disabled={archived} defaultValue={product?.description} className="campo resize-y" aria-invalid={!!errors.description} />
          {errors.description && <p className="mt-1.5 text-sm text-esc">{errors.description}</p>}
        </div>
        <Field label="Preço em reais" name="price" inputMode="decimal" defaultValue={product?.price.replace('.', ',')} required disabled={archived} className="max-w-48" error={priceError ?? errors.price} />
        <fieldset disabled={archived}>
          <legend className="rotulo mb-2 text-[0.9375rem]">Categorias</legend>
          <div className="flex flex-wrap gap-2">
            {categories.data?.map(category => (
              <label key={category.id} className="flex min-h-10 cursor-pointer items-center rounded-full border border-[#898d8a] bg-white px-4 has-checked:border-tinta has-checked:bg-tinta has-checked:text-papel has-focus-visible:outline-2 has-focus-visible:outline-offset-2">
                <input type="checkbox" name="categoryIds" value={category.id} defaultChecked={product?.categories.some(item => item.id === category.id)} className="sr-only" />{category.name}
              </label>
            ))}
          </div>
          {errors.categoryIds && <p className="mt-1.5 text-sm text-esc">{errors.categoryIds}</p>}
        </fieldset>
        {failure && !Object.keys(errors).length && <p role="alert" className="border-l-3 border-esc pl-4">{failure.message}</p>}
        <div className="flex flex-wrap items-center gap-4 pt-2">
          {!archived && <button type="submit" className="tecla" disabled={save.isPending}>{save.isPending ? 'Salvando' : product ? 'Salvar produto' : 'Criar produto'}</button>}
          {product && !archived && !archiving && <button type="button" className="elo py-2" onClick={() => setArchiving(true)}>Arquivar</button>}
          <span role="status">{save.isSuccess && 'Produto salvo.'}</span>
        </div>
        {archiving && !archived && (
          <div className="rounded-tecla bg-papel p-4">
            <p>Arquivar tira o produto da loja e da busca. O painel não tem como desarquivar.</p>
            <div className="mt-4 flex gap-3">
              <button type="button" className="tecla tecla-pequena" disabled={archive.isPending} onClick={() => archive.mutate()}>Arquivar produto</button>
              <button type="button" className="tecla tecla-clara tecla-pequena" onClick={() => setArchiving(false)}>Cancelar</button>
            </div>
            {archive.error && <p className="mt-3 text-esc">{archive.error.message}</p>}
          </div>
        )}
      </form>
      <Section title="Fotos">
        {product ? <Images product={product} images={images} setImages={setImages} onUploaded={store} locked={archived} dirty={images !== product.images} />
          : <p className="text-grafite">Crie o produto primeiro. As fotos entram em seguida.</p>}
      </Section>
    </div>
  );
}

const MAX_IMAGES = 8;

function Images({ product, images, setImages, onUploaded, locked, dirty }: {
  product: Product; images: ProductImage[]; setImages(images: ProductImage[]): void; onUploaded(product: Product): void; locked: boolean; dirty: boolean;
}) {
  const [file, setFile] = useState<File | null>(null);
  const [alt, setAlt] = useState('');
  const upload = useMutation({
    mutationFn: () => {
      const form = new FormData();
      form.set('file', file!);
      form.set('alt', alt);
      return post<Product>(`/admin/products/${product.id}/images`, form, { auth: true, timeoutMs: 40_000 });
    },
    onSuccess: onUploaded,
  });
  const move = (index: number, step: number) => {
    const next = [...images];
    const [item] = next.splice(index, 1);
    next.splice(index + step, 0, item!);
    setImages(next);
  };
  const tooBig = !!file && file.size > 5 * 1024 * 1024;
  return (
    <div className="grid gap-6">
      {images.length === 0 && <p className="text-grafite">Sem fotos ainda. A primeira é a que aparece na lista.</p>}
      <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {images.map((image, index) => (
          <li key={image.url}>
            <span className={`block aspect-square rounded-tecla p-3 ${toneOf(product.name)}`}><Photo image={image} sizes="240px" className="size-full" /></span>
            {!locked && (
              <span className="flex justify-between pt-1 text-sm">
                <span className="flex gap-3">
                  <button type="button" className="py-1.5 hover:underline disabled:text-nevoa disabled:no-underline" disabled={index === 0} onClick={() => move(index, -1)} aria-label={`Mover a foto ${index + 1} para antes`}>Antes</button>
                  <button type="button" className="py-1.5 hover:underline disabled:text-nevoa disabled:no-underline" disabled={index === images.length - 1} onClick={() => move(index, 1)} aria-label={`Mover a foto ${index + 1} para depois`}>Depois</button>
                </span>
                <button type="button" className="py-1.5 hover:underline" onClick={() => setImages(images.filter(other => other !== image))} aria-label={`Tirar a foto ${index + 1}`}>Tirar</button>
              </span>
            )}
          </li>
        ))}
      </ul>
      {dirty && <p role="status">Salve o produto para guardar a mudança nas fotos.</p>}
      {!locked && images.length < MAX_IMAGES && (
        <form className="grid gap-4 rounded-tecla bg-papel p-4" onSubmit={event => { event.preventDefault(); upload.mutate(); }}>
          <label className="grid gap-1.5">
            <span className="rotulo text-[0.9375rem]">Nova foto (JPG ou PNG, até 5 MB)</span>
            <input type="file" accept="image/jpeg,image/png" className="text-sm file:mr-3 file:min-h-10 file:cursor-pointer file:rounded-tecla file:border-0 file:bg-white file:px-4" onChange={event => setFile(event.target.files?.[0] ?? null)} />
          </label>
          <Field label="O que a foto mostra" value={alt} onChange={event => setAlt(event.target.value)} maxLength={200} required hint="Leitores de tela falam este texto no lugar da foto." />
          {(tooBig || upload.error) && <p role="alert" className="text-esc">{tooBig ? 'Este arquivo passa de 5 MB.' : upload.error?.message}</p>}
          {dirty && <p className="text-sm text-grafite">Salve as mudanças antes de enviar outra foto.</p>}
          <button type="submit" className="tecla tecla-pequena w-fit" disabled={!file || tooBig || dirty || upload.isPending}>{upload.isPending ? 'Enviando' : 'Enviar foto'}</button>
        </form>
      )}
    </div>
  );
}
