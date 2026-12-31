import type { ReactNode } from 'react';
import ui from './ui.module.css';

export interface Column<T> {
  key: string;
  title: string;
  render: (row: T, index: number) => ReactNode;
  className?: string;
}

interface DataTableProps<T> {
  columns: Column<T>[];
  rows: T[];
  empty?: string;
  rowKey?: (row: T, index: number) => string | number;
}

export function DataTable<T>({ columns, rows, empty = '暂无数据', rowKey }: DataTableProps<T>) {
  if (!rows || rows.length === 0) {
    return <div className={ui.empty}>{empty}</div>;
  }
  return (
    <div className={ui.tableWrap}>
      <table className={ui.table}>
        <thead>
          <tr>
            {columns.map((col) => (
              <th key={col.key} className={col.className}>
                {col.title}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr key={rowKey ? rowKey(row, index) : index}>
              {columns.map((col) => (
                <td key={col.key} className={col.className}>
                  {col.render(row, index)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
