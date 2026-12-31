import classNames from "classnames";
import type { ReactNode } from "react";
import ui from "./ui.module.css";

interface CalloutProps {
  tone?: "info" | "warn" | "ok";
  title?: string;
  children: ReactNode;
}

export function Callout({ tone = "info", title, children }: CalloutProps) {
  return (
    <div
      className={classNames(
        ui.callout,
        tone === "info" && ui.calloutInfo,
        tone === "warn" && ui.calloutWarn,
        tone === "ok" && ui.calloutOk,
      )}
    >
      {title && <span className={ui.calloutTitle}>{title}</span>}
      {children}
    </div>
  );
}
