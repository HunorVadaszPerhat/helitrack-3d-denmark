import { expect, type Page } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { createHmac, randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const CREATE_USER = fileURLToPath(new URL('../../infra/scripts/create-user.sh', import.meta.url));

/** A user of the real sign-in service, with the first password that the administrator gets. */
export class User {
  password: string;
  private secret = '';

  constructor(
    readonly name: string,
    role: string
  ) {
    let output: string;
    try {
      output = this.manage(role);
    } catch {
      // Left over from an earlier run
      output = this.manage('--reset');
      this.changeRole(role);
    }
    // The last word it prints
    this.password = output.trim().split(/\s+/).at(-1)!;
  }

  /** As the administrator does it. Ends the sign-in of this user. */
  changeRole(role: string): void {
    this.manage('--role', role);
  }

  private manage(...options: string[]): string {
    return execFileSync(CREATE_USER, [this.name, ...options], { encoding: 'utf8', stdio: 'pipe' });
  }

  /** The password, the one-time code of a new phone, and a new password. */
  async signInForTheFirstTime(page: Page): Promise<void> {
    await this.enterPassword(page);
    await page.getByRole('link', { name: /Unable to scan/ }).click();
    this.secret = (await page.locator('#kc-totp-secret-key').innerText()).replaceAll(/\s/g, '');
    await page.locator('#totp').fill(this.code());
    await page.getByRole('button', { name: 'Submit' }).click();
    this.password = randomBytes(12).toString('base64');
    await page.getByLabel('New Password', { exact: true }).fill(this.password);
    await page.getByLabel('Confirm password').fill(this.password);
    await page.getByRole('button', { name: 'Submit' }).click();
    await expect(page.getByText(`Signed in as ${this.name}`)).toBeVisible();
  }

  async enterPassword(page: Page): Promise<void> {
    await page.getByLabel(/Username/).fill(this.name);
    await page.getByRole('textbox', { name: 'Password' }).fill(this.password);
    await page.getByRole('button', { name: 'Sign In' }).click();
  }

  /** As the phone shows it (RFC 6238). Each code works once, so a second one is for later. */
  code(stepsAhead = 0): string {
    const bits = [...this.secret]
      .map((char) => 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(char).toString(2).padStart(5, '0'))
      .join('');
    const key = Buffer.from(bits.match(/.{8}/g)!.map((byte) => parseInt(byte, 2)));
    const time = Buffer.alloc(8);
    time.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000) + stepsAhead));
    const hash = createHmac('sha1', key).update(time).digest();
    const at = hash[19]! & 15;
    return String((hash.readUInt32BE(at) & 0x7fffffff) % 1_000_000).padStart(6, '0');
  }
}
