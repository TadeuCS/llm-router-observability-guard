// Verifica overflow horizontal das 4 telas em 390px (tema claro e escuro) e gera os screenshots mobile.
// Uso: com `npm run mock` e `npm run dev` de pe: BASE_URL=http://127.0.0.1:5173 npm run check:mobile
// Opcional: CHROMIUM_PATH (senao usa o do Playwright), SHOTS_DIR (grava PNGs).
import { chromium } from 'playwright-core';

const base = process.env.BASE_URL ?? 'http://127.0.0.1:5173';
const WIDTH = 390;
const screens = [['Visão geral', 'visao-geral'], ['Latência por modelo', 'latencia'], ['Circuit breakers', 'breakers'], ['Guard', 'guard']];

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH || undefined });
let failed = false;
try {
  for (const theme of ['light', 'dark']) {
    for (const [name, slug] of screens) {
      const page = await browser.newPage({ viewport: { width: WIDTH, height: 844 }, colorScheme: theme });
      await page.addInitScript((t) => localStorage.setItem('theme', t), theme);
      await page.goto(base);
      await page.getByRole('button', { name, exact: true }).click();
      await page.getByRole('status', { name: 'Última atualização' }).waitFor();
      const scrollWidth = await page.evaluate(() => document.documentElement.scrollWidth);
      console.log(`${name} (${theme}): scrollWidth=${scrollWidth}`);
      if (scrollWidth > WIDTH) failed = true;
      if (process.env.SHOTS_DIR) await page.screenshot({ path: `${process.env.SHOTS_DIR}/mobile-${slug}-${theme === 'dark' ? 'escuro' : 'claro'}.png`, fullPage: true });
      await page.close();
    }
  }
} finally {
  await browser.close();
}
process.exit(failed ? 1 : 0);
