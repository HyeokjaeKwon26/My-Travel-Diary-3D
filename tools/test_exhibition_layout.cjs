// Optional browser regression check. Run with Node.js, Playwright and Chrome.
const { chromium } = require("playwright");
const fs = require("node:fs"), path = require("node:path"), assert = require("node:assert/strict");
const source = fs.readFileSync(path.join(__dirname, "../app/src/main/assets/photo_exhibition.html"), "utf8");
const frames = ["표지", "첫 번째 장", "야경"].map((name, i) =>
    `<article data-chapter="${i}"><div class="image"><span class="empty">Photo ${i}</span></div>
     <div class="copy"><div class="label">DAY ${i}</div><h2>${name}</h2>
     <p class="note">${"여행에서 본 풍경과 이야기 ".repeat(i === 1 ? 120 : 2)}</p></div></article>`).join("");
(async () => {
    const browser = await chromium.launch({ channel: "chrome", headless: true });
    try {
        for (const [width, height] of [[320, 605], [412, 800], [800, 412]]) {
            const page = await browser.newPage({ viewport: { width, height } });
            await page.evaluate(() => { window.ExhibitionScreen = { showing() {} }; });
            await page.setContent(source.replace("<!--EXHIBITION-->", frames));
            const positions = [];
            for (let i = 0; i < 3; i++) {
                if (i) await page.locator("#next").click();
                const button = await page.locator("#play").boundingBox();
                const photo = await page.locator("article:not([hidden]) .image").boundingBox();
                assert(photo && photo.height > 50 && photo.y + 50 < button.y, "missing photo");
                assert(button.y + button.height <= height - 62 && button.y > height * .50, "controls offscreen");
                positions.push(button.y);
            }
            assert.equal(new Set(positions).size, 1, "play button moved");
            await page.locator("#browse").click();
            assert(await page.locator("#overview").isVisible());
            assert(!(await page.locator("footer").isVisible()));
            await page.close();
            console.log(width, height, positions);
        }
    } finally {
        await browser.close();
    }
})().catch(e => { console.error(e); process.exitCode = 1; });
