import { useQuery } from '@tanstack/react-query';
import { formatDay, plural } from '@/lib/format';
import { reviewsQuery } from '@/lib/queries';
import { Failure, Loading } from '@/ui/states';
import { Stars } from '@/ui/stars';

export function Reviews({ productId, tone }: { productId: string; tone: string }) {
  const { data, isPending, error, refetch } = useQuery(reviewsQuery(productId));
  return (
    <section id="avaliacoes" aria-labelledby="avaliacoes-titulo" className="margem scroll-mt-28 pt-24 lg:pt-36">
      <h2 id="avaliacoes-titulo" className="titulo pb-10 text-[clamp(2.5rem,6vw,6.25rem)]">Quem já usa</h2>
      {isPending ? <><Loading /><div className="bloco h-72 rounded-placa" /></> : !data ? (
        <Failure error={error} retry={() => void refetch()} title="As avaliações não abriram" />
      ) : data.count === 0 || data.average === null ? (
        <p className="max-w-md text-lg">Ninguém avaliou este produto ainda.</p>
      ) : (
        <div className="grid gap-5 lg:grid-cols-[22rem_1fr] lg:gap-5">
          <div className={`flex flex-col justify-between gap-10 self-start rounded-placa p-7 lg:sticky lg:top-28 ${tone}`}>
            <div>
              <p className="titulo numero text-[7rem] leading-[0.8]">{data.average.toLocaleString('pt-BR', { minimumFractionDigits: 1 })}</p>
              <p className="mt-6 flex items-center gap-3"><Stars value={data.average} className="size-5" />{plural(data.count, 'avaliação', 'avaliações')}</p>
            </div>
            <ul className="grid gap-2">
              {data.distribution.map(({ rating, count }) => (
                <li key={rating} className="numero grid grid-cols-[1.2rem_1fr_1.2rem] items-center gap-3 text-sm">
                  <span aria-hidden="true">{rating}</span>
                  <span className="sr-only">{plural(count, 'pessoa deu', 'pessoas deram')} nota {rating}</span>
                  <span aria-hidden="true" className="h-2 overflow-clip rounded-full bg-tinta/15"><span className="block h-full rounded-full bg-tinta" style={{ width: `${(count / data.count) * 100}%` }} /></span>
                  <span aria-hidden="true" className="text-right">{count}</span>
                </li>
              ))}
            </ul>
          </div>
          <ul className="grid gap-5 md:grid-cols-2">
            {data.items.map(review => (
              <li key={review.id} className="flex flex-col justify-between gap-10 rounded-placa bg-white p-7 md:first:col-span-2">
                <div className="grid gap-4">
                  <Stars value={review.rating} />
                  <h3 className="titulo text-3xl leading-[1.05]">{review.title}</h3>
                  <p className="max-w-[38rem] text-lg leading-relaxed">{review.body}</p>
                </div>
                <p className="flex flex-wrap justify-between gap-x-4 text-grafite"><span className="font-medium text-tinta">{review.author}</span><time dateTime={review.createdAt}>{formatDay(review.createdAt)}</time></p>
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
