import eslint from "@eslint/js";
import prettier from "eslint-config-prettier";
import importPlugin from "eslint-plugin-import";
import react from "eslint-plugin-react";
import reactHooks from "eslint-plugin-react-hooks";
import tseslint from "typescript-eslint";

export default tseslint.config(
  { ignores: ["dist/**", "coverage/**", "node_modules/**"] },
  eslint.configs.recommended,
  ...tseslint.configs.recommended,
  react.configs.flat.recommended,
  react.configs.flat["jsx-runtime"],
  reactHooks.configs.flat.recommended,
  {
    plugins: { import: importPlugin },
    settings: {
      react: { version: "detect" },
    },
    rules: {
      "react/no-unescaped-entities": "off",
      "react/prop-types": "off",
      "@typescript-eslint/no-unused-vars": [
        "error",
        { argsIgnorePattern: "^_", varsIgnorePattern: "^_", caughtErrorsIgnorePattern: "^_" },
      ],
      "react-hooks/exhaustive-deps": "error",
      // 同名 key/value 强制简写（isTruncated: isTruncated → isTruncated），支持 --fix
      "object-shorthand": ["warn", "always"],
      // 强制使用 T[] 而不是 Array<T>
      "@typescript-eslint/array-type": ["warn", { default: "array" }],
      // import 排序：三方依赖 → 父目录 → 同目录
      "import/order": [
        "warn",
        {
          groups: ["builtin", "external", "internal", "parent", "sibling", "index"],
          "newlines-between": "ignore",
        },
      ],
    },
  },
  // 类型声明文件只做环境声明，不检查 import 顺序
  {
    files: ["src/**/*.d.ts"],
    rules: {
      "import/order": "off",
    },
  },
  prettier,
);
