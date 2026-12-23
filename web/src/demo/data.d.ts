declare module 'virtual:demo-data' {
  interface SeedReview { product: string; rating: number; author: string; title: string; body: string; daysAgo: number; featured?: boolean }
  const data: {
    products: { id: string; slug: string; name: string; price: string; description: string; categories: string[]; images: { url: string; alt: string }[] }[];
    categories: { id: string; slug: string }[];
    reviews: SeedReview[];
    credits: { use: string; name: string; url: string }[];
  };
  export default data;
}
