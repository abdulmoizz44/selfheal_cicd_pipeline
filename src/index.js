import React from 'react';
import ReactDOM from 'react-dom/client';
import './index.css';
import App from './App';
import reportWebVitals from './reportWebVitals';

// Global error logging
// window.addEventListener('error', (event) => {
//   console.log('error');
//   console.error('Global Error:', event.error);
// });

// window.addEventListener('unhandledrejection', (event) => {
//   console.log('error');
//   console.error('Unhandled Promise Rejection:', event.reason);
// });

const root = ReactDOM.createRoot(document.getElementById('root'));
root.render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);

// If you want to start measuring performance in your app, pass a function
// to log results (for example: reportWebVitals(console.log))
// or send to an analytics endpoint. Learn more: https://bit.ly/CRA-vitals
reportWebVitals();
