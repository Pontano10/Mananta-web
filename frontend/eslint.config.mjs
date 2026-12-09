import js from '@eslint/js';
import tseslint from 'typescript-eslint';
import angular from 'angular-eslint';
import { defineConfig } from 'eslint/config';

const globalesNode = {
    process: 'readonly',
    console: 'readonly',
    URL: 'readonly',
};

export default defineConfig([
    {
        ignores: [
            'dist/**',
            'node_modules/**',
            '.angular/**',
            'coverage/**',
            'playwright-report/**',
            'test-results/**',
        ],
    },
    {
        files: ['**/*.mjs'],
        extends: [js.configs.recommended],
        languageOptions: { globals: globalesNode },
    },
    {
        files: ['e2e/**/*.ts', 'playwright.config.ts'],
        extends: [js.configs.recommended, ...tseslint.configs.recommended],
        languageOptions: { globals: globalesNode },
    },
    {
        files: ['src/**/*.ts'],
        extends: [
            js.configs.recommended,
            ...tseslint.configs.recommended,
            ...angular.configs.tsRecommended,
        ],
        processor: angular.processInlineTemplates,
        rules: {
            '@angular-eslint/component-selector': [
                'error',
                { type: 'element', prefix: 'mn', style: 'kebab-case' },
            ],
            '@angular-eslint/directive-selector': [
                'error',
                { type: 'attribute', prefix: 'mn', style: 'camelCase' },
            ],
            '@angular-eslint/prefer-on-push-component-change-detection': 'error',
            '@angular-eslint/component-max-inline-declarations': [
                'error',
                { template: 0, styles: 0 },
            ],
            // La sesión es una cookie HttpOnly: nada de datos ni tokens en el almacenamiento del navegador.
            'no-restricted-globals': [
                'error',
                {
                    name: 'localStorage',
                    message: 'Prohibido: la sesión vive en una cookie HttpOnly (S02, amenazas).',
                },
                {
                    name: 'sessionStorage',
                    message: 'Prohibido: la sesión vive en una cookie HttpOnly (S02, amenazas).',
                },
            ],
            'no-restricted-properties': [
                'error',
                {
                    object: 'window',
                    property: 'localStorage',
                    message: 'Prohibido el almacenamiento local.',
                },
                {
                    object: 'window',
                    property: 'sessionStorage',
                    message: 'Prohibido el almacenamiento local.',
                },
            ],
            'no-restricted-syntax': [
                'error',
                {
                    selector: 'MemberExpression[property.name=/^bypassSecurityTrust/]',
                    message: 'No se desactiva el saneado de Angular (XSS).',
                },
            ],
        },
    },
    {
        // Las pruebas pueden declarar componentes de apoyo con la plantilla en línea.
        files: ['src/**/*.spec.ts'],
        rules: { '@angular-eslint/component-max-inline-declarations': 'off' },
    },
    {
        files: ['src/**/*.html'],
        extends: [...angular.configs.templateRecommended, ...angular.configs.templateAccessibility],
        rules: {
            '@angular-eslint/template/prefer-control-flow': 'error',
            '@angular-eslint/template/button-has-type': 'error',
        },
    },
]);
