import { expect, type Page } from '@playwright/test';

export class MappingsPage {
  constructor(private readonly page: Page) {}

  async goto() {
    await this.page.goto('/mappings');
    await expect(
        this.page.getByRole('heading', {
          name: 'Field Mappings',
          exact: true,
        })
    ).toBeVisible();
  }

  async openCreateModal() {
    const createBtn = this.page.getByRole('button', {
      name: /Create( First)? Mapping/,
    });
    await createBtn.first().click();
    await expect(
      this.page.getByRole('dialog')
    ).toBeVisible();
  }

  async fillMappingForm(
    name: string,
    fields: {
      external_ref: string;
      full_name: string;
      email: string;
      phone: string;
      country_code: string;
    }
  ) {
    const dialog = this.page.getByRole('dialog');
    await dialog.getByLabel('Mapping Name').fill(name);

    const inputs = dialog.locator('input[placeholder="CSV column header"]');
    if ((await inputs.count()) === 5) {
      await inputs.nth(0).fill(fields.external_ref);
      await inputs.nth(1).fill(fields.full_name);
      await inputs.nth(2).fill(fields.email);
      await inputs.nth(3).fill(fields.phone);
      await inputs.nth(4).fill(fields.country_code);
    } else {
      const selects = dialog.locator('input[placeholder="Select CSV column"]');
      const values = [
        fields.external_ref,
        fields.full_name,
        fields.email,
        fields.phone,
        fields.country_code,
      ];
      for (let i = 0; i < 5; i++) {
        await selects.nth(i).click();
        await this.page
          .getByRole('option', { name: values[i], exact: true })
          .click();
      }
    }
  }

  async saveCreate() {
    await this.page
      .getByRole('dialog')
      .getByRole('button', { name: 'Create Mapping' })
      .click();
  }

  async saveNewVersion() {
    await this.page
      .getByRole('dialog')
      .getByRole('button', { name: 'Save New Version' })
      .click();
  }

  async uploadSampleCsvInModal(file: {
    name: string;
    mimeType: string;
    buffer: Buffer;
  }) {
    const dialog = this.page.getByRole('dialog');
    const fileInput = dialog.locator('input[type="file"]');
    await fileInput.setInputFiles(file);
  }
}
